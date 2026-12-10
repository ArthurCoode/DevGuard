/**
 * httpOnly e não localStorage: qualquer JavaScript da página lê o localStorage (XSS, dependência comprometida);
 * o cookie httpOnly só volta ao servidor do Next. Não importa next/headers porque o proxy.ts também usa este arquivo.
 */

export const ACCESS_COOKIE = "dg_access";
export const REFRESH_COOKIE = "dg_refresh";

/** Mesmo valor do backend (devguard.session.refresh-token-ttl). */
const REFRESH_MAX_AGE_SECONDS = 30 * 24 * 60 * 60;

/** Renova um pouco antes de vencer, para não pegar um 401 no meio da página. */
const EXPIRY_MARGIN_SECONDS = 30;

export type AuthTokens = {
  accessToken: string;
  refreshToken: string;
  expiresIn: number;
};

type CookieOptions = {
  httpOnly: boolean;
  secure: boolean;
  sameSite: "lax";
  path: string;
  maxAge: number;
};

type CookieWriter = {
  set(name: string, value: string, options: CookieOptions): unknown;
};

function options(maxAge: number): CookieOptions {
  return {
    httpOnly: true, // invisível para o JavaScript do navegador
    secure: process.env.NODE_ENV === "production", // só HTTPS em produção
    sameSite: "lax", // não vai em POSTs vindos de outros sites (proteção contra CSRF)
    path: "/",
    maxAge,
  };
}

export function writeAuthCookies(store: CookieWriter, tokens: AuthTokens) {
  store.set(ACCESS_COOKIE, tokens.accessToken, options(tokens.expiresIn));
  store.set(REFRESH_COOKIE, tokens.refreshToken, options(REFRESH_MAX_AGE_SECONDS));
}

export function clearAuthCookies(store: CookieWriter) {
  store.set(ACCESS_COOKIE, "", options(0));
  store.set(REFRESH_COOKIE, "", options(0));
}

/** Lê o "exp" sem validar a assinatura: aqui só se decide quando renovar; quem confia no token é a API. */
export function isExpiringSoon(jwt: string, nowSeconds = Date.now() / 1000): boolean {
  try {
    const payload = JSON.parse(base64UrlDecode(jwt.split(".")[1] ?? ""));
    return typeof payload.exp !== "number" || payload.exp - EXPIRY_MARGIN_SECONDS <= nowSeconds;
  } catch {
    return true; // token ilegível: trate como vencido
  }
}

function base64UrlDecode(value: string): string {
  const base64 = value.replace(/-/g, "+").replace(/_/g, "/");
  const padded = base64 + "=".repeat((4 - (base64.length % 4)) % 4);
  return atob(padded);
}

/** Anti open redirect: só caminhos internos. "//site.com" também é externo. */
export function safeNextPath(value: unknown): string {
  if (typeof value !== "string" || !value.startsWith("/") || value.startsWith("//") || value.startsWith("/\\")) {
    return "/";
  }
  return value;
}
