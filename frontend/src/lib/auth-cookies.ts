/**
 * Cookies de sessão do BFF (Backend for Frontend).
 *
 * POR QUE COOKIES httpOnly E NÃO localStorage?
 * Um token no localStorage pode ser lido por QUALQUER JavaScript da página.
 * Se um dia entrar um script malicioso (XSS, dependência comprometida), ele
 * rouba o token. Um cookie httpOnly não é visível para JavaScript nenhum: o
 * navegador só o envia de volta ao nosso servidor Next, que conversa com a API.
 * Resultado: os tokens NUNCA chegam ao código do navegador.
 *
 * Este arquivo não importa nada de "next/headers" porque também é usado pelo
 * proxy.ts, que trabalha com os cookies da requisição/resposta diretamente.
 */

export const ACCESS_COOKIE = "dg_access";
export const REFRESH_COOKIE = "dg_refresh";

/** Mesmo valor do backend (devguard.session.refresh-token-ttl). */
const REFRESH_MAX_AGE_SECONDS = 30 * 24 * 60 * 60;

/** Renova o access token um pouco ANTES de vencer, para não pegar um 401 no meio da página. */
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

/** Qualquer objeto com .set(nome, valor, opções): cookies() do Next ou response.cookies do proxy. */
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

/**
 * Lê o "exp" do JWT SEM validar a assinatura. Pode isso? Pode, porque aqui
 * só decidimos QUANDO renovar. Quem confia (ou não) no token é a API, que
 * valida a assinatura em toda requisição.
 */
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

/**
 * Proteção contra "open redirect": depois do login voltamos para ?next=...,
 * mas só aceitamos caminhos INTERNOS. Sem isso, um link como
 * /login?next=https://site-falso.com levaria o usuário, já logado, para fora.
 * "//site.com" também é externo (o navegador entende como outro domínio).
 */
export function safeNextPath(value: unknown): string {
  if (typeof value !== "string" || !value.startsWith("/") || value.startsWith("//") || value.startsWith("/\\")) {
    return "/";
  }
  return value;
}
