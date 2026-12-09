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
 * Proxy (o antigo "middleware" — renomeado no Next 16) roda ANTES de cada
 * requisição. Aqui ele faz duas coisas:
 *
 * 1) PORTEIRO OTIMISTA: sem cookie de sessão, nem tenta renderizar a página
 *    protegida — manda para o /login lembrando de onde veio (?next=).
 *    "Otimista" porque só olha se o cookie existe; quem valida de verdade
 *    é a API, em toda chamada.
 *
 * 2) RENOVAÇÃO SILENCIOSA: o access token vale 15 minutos. Se venceu (ou
 *    está para vencer), troca o refresh token por um par novo ANTES de a
 *    página rodar. Por que aqui? Server Components não podem gravar cookies;
 *    o proxy pode — e ainda repassa os tokens novos para a própria requisição.
 */

const AUTH_PAGES = ["/login", "/register"];
/*
 * Públicas: abertas com ou sem login. Quem esqueceu a senha não está logado;
 * e o link de confirmação de e-mail pode ser aberto no celular, sem sessão.
 */
const PUBLIC_PATHS = ["/auth/expired", "/forgot-password", "/reset-password", "/verify-email"];

export async function proxy(request: NextRequest) {
  const { pathname, search } = request.nextUrl;
  const accessToken = request.cookies.get(ACCESS_COOKIE)?.value;
  const refreshToken = request.cookies.get(REFRESH_COOKIE)?.value;

  if (PUBLIC_PATHS.some((path) => pathname.startsWith(path))) {
    return NextResponse.next();
  }

  if (AUTH_PAGES.some((path) => pathname === path || pathname.startsWith(`${path}/`))) {
    // Já logado? Não faz sentido ver a tela de login.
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
    // Refresh recusado: sessão revogada, expirada ou token reutilizado.
    const response = NextResponse.redirect(new URL("/login", request.url));
    clearAuthCookies(response.cookies);
    return response;
  }

  // Os tokens novos valem JÁ nesta requisição (a página vai ler o cookie)...
  request.cookies.set(ACCESS_COOKIE, tokens.accessToken);
  request.cookies.set(REFRESH_COOKIE, tokens.refreshToken);
  const response = NextResponse.next({ request: { headers: request.headers } });
  // ...e o navegador guarda o par novo para as próximas.
  writeAuthCookies(response.cookies, tokens);
  return response;
}

/**
 * "SINGLE-FLIGHT": o refresh token é ROTATIVO (cada uso gera outro e mata o
 * anterior). Se o navegador disparar 3 requisições ao mesmo tempo com o token
 * vencido (navegação + prefetches), as 3 tentariam renovar com o MESMO refresh
 * token — e só a primeira conseguiria; as outras derrubariam o usuário.
 *
 * Solução: a primeira requisição faz o refresh e guarda a PROMESSA do
 * resultado; as que chegam em seguida com o mesmo token esperam essa mesma
 * promessa. Uma chamada à API, todo mundo recebe o par novo.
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
  // Não roda para arquivos estáticos, imagens otimizadas e ícones.
  matcher: ["/((?!_next/static|_next/image|favicon.ico|.*\\.(?:svg|png|jpg|jpeg|gif|webp|ico)$).*)"],
};
