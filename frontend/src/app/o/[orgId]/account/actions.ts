"use server";

import { refresh } from "next/cache";
import { cookies } from "next/headers";
import { redirect, unstable_rethrow } from "next/navigation";
import { clearAuthCookies } from "@/lib/auth-cookies";
import { ApiError, api, errorMessage } from "@/lib/api";
import { getMe } from "@/lib/data";

export type AccountState = { error?: string; ok?: string };

function message(error: unknown) {
  return error instanceof ApiError ? error.message : errorMessage(error);
}

export async function resendVerification(): Promise<AccountState> {
  try {
    await api("/api/me/email-verification", { method: "POST" });
    return { ok: "Mandamos o link de confirmação. Ele vale por 24 horas." };
  } catch (error) {
    unstable_rethrow(error);
    return { error: message(error) };
  }
}

/**
 * Trocar a senha logado manda o link para o e-mail: quem pegou o computador desbloqueado não troca a senha
 * sem acesso também à caixa de entrada. O e-mail vem do servidor (getMe), nunca do formulário.
 */
export async function sendPasswordLink(): Promise<AccountState> {
  try {
    const me = await getMe();
    await api("/api/auth/password/forgot", { method: "POST", body: { email: me.email }, anonymous: true });
    return { ok: `Mandamos um link para ${me.email}. Ele vale por 30 minutos.` };
  } catch (error) {
    unstable_rethrow(error);
    return { error: message(error) };
  }
}

export async function revokeSession(sessionId: string): Promise<AccountState> {
  try {
    await api(`/api/me/sessions/${sessionId}`, { method: "DELETE" });
    refresh();
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: message(error) };
  }
}

/** values: o React limpa o formulário depois de cada envio; a confirmação digitada volta, a senha não (de propósito). */
export type DeleteState = {
  error?: string;
  fieldErrors?: { password?: string; confirmation?: string };
  values?: { confirmation: string };
};

/** Exclusão definitiva (LGPD, art. 18, VI). A API confere senha e confirmação de novo: o front só adianta o erro. */
export async function deleteAccount(_previous: DeleteState, formData: FormData): Promise<DeleteState> {
  const password = String(formData.get("password") ?? "");
  const confirmation = String(formData.get("confirmation") ?? "").trim();
  const fieldErrors: DeleteState["fieldErrors"] = {};
  if (!password) fieldErrors.password = "Digite sua senha.";
  if (confirmation !== "EXCLUIR") fieldErrors.confirmation = "Digite EXCLUIR, em maiúsculas.";
  const values = { confirmation };
  if (fieldErrors.password || fieldErrors.confirmation) return { fieldErrors, values };

  try {
    await api("/api/me", { method: "DELETE", body: { password, confirmation } });
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && error.message === "Senha incorreta.") {
      return { fieldErrors: { password: error.message }, values };
    }
    return { error: message(error), values };
  }
  clearAuthCookies(await cookies());
  redirect("/login?conta=excluida");
}
