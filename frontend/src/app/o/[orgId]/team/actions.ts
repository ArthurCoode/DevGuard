"use server";

import { redirect, unstable_rethrow } from "next/navigation";
import { refresh } from "next/cache";
import { z } from "zod";
import { ApiError, api, errorMessage } from "@/lib/api";
import type { CreatedInvitation, Role } from "@/lib/types";

/**
 * A permissão é decidida pela API (MembershipPolicy); a tela só esconde o que não pode.
 * Quando a API recusa, mostra a mensagem dela, que explica o motivo exato.
 */

export type TeamState = { error?: string; fieldErrors?: Record<string, string>; values?: Record<string, string> };
export type InviteState = TeamState & { created?: CreatedInvitation };

const ROLES = ["OWNER", "ADMIN", "DEVELOPER", "VIEWER"] as const satisfies readonly Role[];

function teamError(error: unknown): string {
  return error instanceof ApiError ? error.message : errorMessage(error);
}

const inviteSchema = z.object({
  email: z.email("Informe um e-mail válido.").max(254),
  role: z.enum(ROLES, "Escolha um papel."),
});

export async function inviteMember(organizationId: string, _previous: InviteState, formData: FormData): Promise<InviteState> {
  const values = { email: String(formData.get("email") ?? "").trim(), role: String(formData.get("role") ?? "VIEWER") };
  const parsed = inviteSchema.safeParse(values);
  if (!parsed.success) {
    const fieldErrors: Record<string, string> = {};
    for (const issue of parsed.error.issues) fieldErrors[String(issue.path[0])] ??= issue.message;
    return { fieldErrors, values };
  }
  try {
    const created = await api<CreatedInvitation>(`/api/organizations/${organizationId}/invitations`, {
      method: "POST",
      body: parsed.data,
    });
    refresh();
    // O token volta só para esta tela, uma vez: não é guardado em lugar nenhum.
    return { created };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && error.status === 409) {
      return { fieldErrors: { email: error.message }, values };
    }
    return { error: teamError(error), values };
  }
}

export async function revokeInvitation(organizationId: string, invitationId: string): Promise<TeamState> {
  try {
    await api(`/api/organizations/${organizationId}/invitations/${invitationId}`, { method: "DELETE" });
    refresh();
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: teamError(error) };
  }
}

export async function changeRole(organizationId: string, userId: string, role: Role): Promise<TeamState> {
  if (!ROLES.includes(role)) return { error: "Papel inválido." };
  try {
    await api(`/api/organizations/${organizationId}/members/${userId}`, { method: "PATCH", body: { role } });
    refresh();
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: teamError(error) };
  }
}

export async function removeMember(organizationId: string, userId: string): Promise<TeamState> {
  try {
    await api(`/api/organizations/${organizationId}/members/${userId}`, { method: "DELETE" });
    refresh();
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: teamError(error) };
  }
}

/** Depois de sair, esta empresa some do menu: volta para o início. */
export async function leaveOrganization(organizationId: string, myUserId: string): Promise<TeamState> {
  try {
    await api(`/api/organizations/${organizationId}/members/${myUserId}`, { method: "DELETE" });
  } catch (error) {
    unstable_rethrow(error);
    return { error: teamError(error) };
  }
  redirect("/");
}
