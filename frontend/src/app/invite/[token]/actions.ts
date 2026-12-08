"use server";

import { redirect, unstable_rethrow } from "next/navigation";
import { ApiError, api, errorMessage } from "@/lib/api";
import type { JoinedOrganization } from "@/lib/types";

export type AcceptState = { error?: string; reason?: "invalid" | "wrong-email" | "already-member" };

/**
 * Aceitar o convite é um POST de propósito — nunca acontece só por ABRIR o
 * link. Um GET que muda estado seria disparado por pré-carregamento do
 * navegador, por pré-visualização de link no WhatsApp ou por um robô que
 * "visita" o endereço. Abrir mostra a tela; o clique em "Aceitar" decide.
 */
export async function acceptInvitation(token: string): Promise<AcceptState> {
  let joined: JoinedOrganization;
  try {
    joined = await api<JoinedOrganization>("/api/invitations/accept", { method: "POST", body: { token } });
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError) {
      if (error.status === 404) return { reason: "invalid", error: "Este convite não vale mais: ele venceu, foi cancelado ou já foi usado." };
      if (error.status === 403) return { reason: "wrong-email", error: error.message };
      if (error.status === 409) return { reason: "already-member", error: "Você já faz parte desta empresa." };
    }
    return { error: errorMessage(error) };
  }
  redirect(`/o/${joined.id}/projects`);
}
