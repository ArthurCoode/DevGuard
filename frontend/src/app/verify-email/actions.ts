"use server";

import { api, ApiError } from "@/lib/api";

export type VerifyState = { done?: boolean; error?: string };

/** Confirma o e-mail. É POST disparado por clique, pelo mesmo motivo do convite (GET não muda dados). */
export async function verifyEmail(token: string): Promise<VerifyState> {
  try {
    await api("/api/auth/email/verify", { method: "POST", body: { token }, anonymous: true });
    return { done: true };
  } catch (error) {
    return { error: error instanceof ApiError ? error.message : "Algo deu errado. Tente de novo." };
  }
}
