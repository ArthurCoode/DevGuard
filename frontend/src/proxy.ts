import { NextResponse } from "next/server";
import type { NextRequest } from "next/server";
import {
  ACCESS_COOKIE,
  REFRESH_COOKIE,
  clearAuthCookies,
  isExpiringSoon,
  writeAuthCookies,
  type AuthTokens,
} from "@/lib/auth-cookies";
import { API_URL } from "@/lib/config";

/**
 * Porteiro otimista: sem cookie, manda para /login com ?next= (quem valida de verdade é a API).
 * Renovação silenciosa: troca o refresh token antes de a página rodar, porque Server Components não gravam cookies.
 */

const AUTH_PAGES = ["/login", "/register"];
/* Abertas com ou sem login: quem esqueceu a senha não está logado, e o link de confirmação pode ser aberto no celular. */
const PUBLIC_PATHS = ["/auth/expired", "/forgot-password", "/reset-password", "/verify-email", "/termos", "/privacidade"];

export async function proxy(request: NextRequest) {
  const { pathname, search } = request.nextUrl;
  const accessToken = request.cookies.get(ACCESS_COOKIE)?.value;
  const refreshToken = request.cookies.get(REFRESH_COOKIE)?.value;

  if (PUBLIC_PATHS.some((path) => pathname.startsWith(path))) {
    return NextResponse.next();
  }

  if (AUTH_PAGES.some((path) => pathname === path || pathname.startsWith(`${path}/`))) {
    return refreshToken ? NextResponse.redirect(new URL("/", request.url)) : NextResponse.next();
  }

  if (!refreshToken) {
    const login = new URL("/login", request.url);
    if (pathname !== "/") {
      login.searchParams.set("next", pathname + search);
    }
    return NextResponse.redirect(login);
  }

  if (accessToken && !isExpiringSoon(accessToken)) {
    return NextResponse.next();
  }

  const tokens = await refreshOnce(refreshToken);
  if (!tokens) {
    const response = NextResponse.redirect(new URL("/login", request.url));
    clearAuthCookies(response.cookies);
    return response;
  }

  // Os tokens novos valem já nesta requisição...
  request.cookies.set(ACCESS_COOKIE, tokens.accessToken);
  request.cookies.set(REFRESH_COOKIE, tokens.refreshToken);
  const response = NextResponse.next({ request: { headers: request.headers } });
  // ...e o navegador guarda o par novo para as próximas.
  writeAuthCookies(response.cookies, tokens);
  return response;
}

/**
 * Single-flight: o refresh token é rotativo. Várias requisições simultâneas com o token vencido (navegação + prefetch)
 * tentariam renovar com o mesmo token, e só a primeira conseguiria. A primeira guarda a promessa; as outras esperam por ela.
 */
const inFlight = new Map<string, Promise<AuthTokens | null>>();
const SHARE_RESULT_FOR_MS = 10_000;

function refreshOnce(refreshToken: string): Promise<AuthTokens | null> {
  const existing = inFlight.get(refreshToken);
  if (existing) {
    return existing;
  }
  const promise = callRefresh(refreshToken);
  inFlight.set(refreshToken, promise);
  setTimeout(() => inFlight.delete(refreshToken), SHARE_RESULT_FOR_MS);
  return promise;
}

async function callRefresh(refreshToken: string): Promise<AuthTokens | null> {
  try {
    const response = await fetch(`${API_URL}/api/auth/refresh`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Accept: "application/json" },
      body: JSON.stringify({ refreshToken }),
      cache: "no-store",
    });
    if (!response.ok) {
      return null;
    }
    return (await response.json()) as AuthTokens;
  } catch {
    return null;
  }
}

export const config = {
  matcher: ["/((?!_next/static|_next/image|favicon.ico|.*\\.(?:svg|png|jpg|jpeg|gif|webp|ico)$).*)"],
};
