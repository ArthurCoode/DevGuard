"use server";

import { refresh } from "next/cache";
import { unstable_rethrow } from "next/navigation";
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
 * Trocar a senha estando logado reaproveita o "esqueci minha senha": o link
 * vai para o e-mail. Assim, quem pegou o computador desbloqueado de alguém
 * não consegue trocar a senha sem acesso também à caixa de entrada.
 * O e-mail vem do servidor (getMe), nunca do formulário.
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
