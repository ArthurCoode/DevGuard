import "server-only";

import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import { ACCESS_COOKIE } from "./auth-cookies";
import { API_URL } from "./config";

/**
 * Cliente da API para o SERVIDOR do Next (Server Components e Server Actions).
 *
 * import "server-only": se alguém importar este arquivo num Client Component
 * por engano, o build FALHA. É a garantia de que o código que mexe com o
 * token nunca vai parar no navegador.
 */

/** Erro da API no formato ProblemDetail (RFC 9457), que o backend já devolve. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
    readonly fieldErrors: Record<string, string> = {},
  ) {
    super(message);
    this.name = "ApiError";
  }
}

type ApiOptions = {
  method?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE";
  body?: unknown;
  /**
   * Upload (multipart). NÃO definimos o Content-Type: o fetch monta sozinho
   * "multipart/form-data; boundary=..." — se escrevermos à mão, falta o
   * boundary e o servidor não consegue separar as partes.
   */
  form?: FormData;
  /** Para login/cadastro/refresh: rotas que não levam o access token. */
  anonymous?: boolean;
};

export async function api<T>(path: string, { method = "GET", body, form, anonymous = false }: ApiOptions = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: "application/json" };
  if (body !== undefined) {
    headers["Content-Type"] = "application/json";
  }
  if (!anonymous) {
    const token = (await cookies()).get(ACCESS_COOKIE)?.value;
    if (token) {
      headers.Authorization = `Bearer ${token}`;
    }
  }

  let response: Response;
  try {
    response = await fetch(`${API_URL}${path}`, {
      method,
      headers,
      body: form ?? (body === undefined ? undefined : JSON.stringify(body)),
      cache: "no-store",
    });
  } catch {
    throw new ApiError(503, "Não foi possível falar com a API da DevGuard. Ela está rodando?");
  }

  if (response.status === 401 && !anonymous) {
    // A sessão acabou (revogada, expirada, usuário removido). O route handler
    // limpa os cookies e manda para o login — redirecionar direto para /login
    // com os cookies antigos faria o proxy devolver o usuário para cá em loop.
    redirect("/auth/expired");
  }

  if (!response.ok) {
    throw await toApiError(response);
  }

  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

async function toApiError(response: Response): Promise<ApiError> {
  try {
    const problem = await response.json();
    return new ApiError(
      response.status,
      problem.detail ?? problem.title ?? `Erro ${response.status}`,
      problem.errors ?? {},
    );
  } catch {
    return new ApiError(response.status, `Erro ${response.status} na API.`);
  }
}

/** Mensagem amigável para exibir ao usuário a partir de qualquer erro. */
export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 403) {
      return "Seu papel nesta organização não permite esta ação.";
    }
    return error.message;
  }
  return "Algo deu errado. Tente de novo.";
}
