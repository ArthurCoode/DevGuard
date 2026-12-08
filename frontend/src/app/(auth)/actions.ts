"use server";

import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import { z } from "zod";
import { ApiError, api } from "@/lib/api";
import { clearAuthCookies, safeNextPath, writeAuthCookies, type AuthTokens } from "@/lib/auth-cookies";

/**
 * Server Actions: funções que rodam NO SERVIDOR mas são chamadas por um
 * <form> no navegador. O Next cuida do POST, da serialização e de proteções
 * como checagem de origem. É aqui que os tokens chegam da API e viram
 * cookies httpOnly — o navegador nunca vê o JSON com os tokens.
 */

export type FormState = {
  error?: string;
  fieldErrors?: Record<string, string>;
  values?: Record<string, string>;
};

/*
 * Validação com zod no servidor. A API também valida (ela é a fonte da
 * verdade), mas validar aqui dá mensagens melhores e evita uma ida à API
 * com dados claramente errados. NUNCA confie só na validação do navegador:
 * qualquer um pode mandar um POST direto.
 */
const loginSchema = z.object({
  email: z.email("Informe um e-mail válido."),
  password: z.string().min(1, "Informe a senha."),
});

const registerSchema = z.object({
  name: z.string().trim().min(1, "Informe seu nome.").max(120),
  email: z.email("Informe um e-mail válido.").max(254),
  password: z.string().min(8, "A senha precisa ter pelo menos 8 caracteres.").max(72),
  organizationName: z.string().trim().min(1, "Informe o nome da empresa.").max(120),
});

export async function login(_previous: FormState, formData: FormData): Promise<FormState> {
  const values = { email: String(formData.get("email") ?? "").trim() };
  const parsed = loginSchema.safeParse({ email: values.email, password: formData.get("password") });
  if (!parsed.success) {
    return { fieldErrors: flatten(parsed.error), values };
  }

  try {
    const tokens = await api<AuthTokens>("/api/auth/login", { method: "POST", body: parsed.data, anonymous: true });
    writeAuthCookies(await cookies(), tokens);
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      // Mensagem genérica de propósito: não contamos se o e-mail existe.
      return { error: "E-mail ou senha incorretos.", values };
    }
    return { error: describe(error), values };
  }

  // redirect() fora do try: ele funciona LANÇANDO uma exceção especial, que
  // o catch acima engoliria.
  redirect(safeNextPath(formData.get("next")));
}

export async function register(_previous: FormState, formData: FormData): Promise<FormState> {
  const values = {
    name: String(formData.get("name") ?? ""),
    email: String(formData.get("email") ?? "").trim(),
    organizationName: String(formData.get("organizationName") ?? ""),
  };
  const parsed = registerSchema.safeParse({ ...values, password: formData.get("password") });
  if (!parsed.success) {
    return { fieldErrors: flatten(parsed.error), values };
  }

  try {
    const tokens = await api<AuthTokens>("/api/auth/register", { method: "POST", body: parsed.data, anonymous: true });
    writeAuthCookies(await cookies(), tokens);
  } catch (error) {
    if (error instanceof ApiError && error.status === 409) {
      return { fieldErrors: { email: "Já existe uma conta com este e-mail." }, values };
    }
    return { error: describe(error), fieldErrors: error instanceof ApiError ? error.fieldErrors : undefined, values };
  }

  // Quem veio de um convite volta para ele (safeNextPath só aceita caminhos internos).
  redirect(safeNextPath(formData.get("next")));
}

/**
 * Revoga a sessão NA API (o refresh token deixa de valer) e apaga os cookies.
 * Opcional: um campo "next" no formulário — usado no convite aberto com a
 * conta errada ("sair e entrar com o e-mail convidado" e voltar ao convite).
 */
export async function logout(formData?: FormData): Promise<void> {
  try {
    await api("/api/auth/logout", { method: "POST" });
  } catch {
    // Mesmo se a API falhar, o usuário quer sair: apagamos os cookies de qualquer jeito.
  }
  clearAuthCookies(await cookies());
  const next = safeNextPath(formData?.get("next"));
  redirect(next === "/" ? "/login" : `/login?next=${encodeURIComponent(next)}`);
}

function flatten(error: z.ZodError): Record<string, string> {
  const result: Record<string, string> = {};
  for (const issue of error.issues) {
    const field = String(issue.path[0] ?? "form");
    result[field] ??= issue.message;
  }
  return result;
}

function describe(error: unknown): string {
  return error instanceof ApiError ? error.message : "Algo deu errado. Tente de novo.";
}
