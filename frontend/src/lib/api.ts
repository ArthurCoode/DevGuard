import "server-only";

import { cookies, headers as requestHeaders } from "next/headers";
import { redirect } from "next/navigation";
import { ACCESS_COOKIE } from "./auth-cookies";
import { API_URL } from "./config";

/**
 * import "server-only": importar isto num Client Component quebra o build, então o código que mexe
 * com o token nunca vai parar no navegador.
 */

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
  /** Sem Content-Type: o fetch monta "multipart/form-data; boundary=..."; escrito à mão, faltaria o boundary. */
  form?: FormData;
  anonymous?: boolean;
};

export async function api<T>(path: string, { method = "GET", body, form, anonymous = false }: ApiOptions = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: "application/json" };
  if (body !== undefined) {
    headers["Content-Type"] = "application/json";
  }
  // Quem chama a API é o servidor do Next: sem isto, todas as sessões teriam o User-Agent do Node.
  // É só um rótulo; nada de segurança depende dele.
  const userAgent = await browserUserAgent();
  if (userAgent) {
    headers["User-Agent"] = userAgent;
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
    // O route handler limpa os cookies antes do /login: com os cookies antigos, o proxy devolveria para cá em loop.
    redirect("/auth/expired");
  }

  if (!response.ok) {
    throw await toApiError(response);
  }

  // 204 e 202 vêm sem corpo, e response.json() num corpo vazio lança erro.
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

async function browserUserAgent(): Promise<string | null> {
  try {
    return (await requestHeaders()).get("user-agent");
  } catch {
    // Fora de uma requisição (ex.: no build) não há navegador.
    return null;
  }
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

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 403) {
      return "Seu papel nesta organização não permite esta ação.";
    }
    return error.message;
  }
  return "Algo deu errado. Tente de novo.";
}
