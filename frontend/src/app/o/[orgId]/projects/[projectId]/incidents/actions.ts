"use server";

import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { api, errorMessage } from "@/lib/api";
import type { IncidentDetail, IncidentStatus, Severity } from "@/lib/types";

/**
 * Ações sobre um incidente. Mesma lição da integridade: a mudança aparece em
 * MAIS de uma tela (detalhe, lista, resumo), e a lista pode estar pré-carregada
 * pelo prefetch dos links. Por isso revalidatePath(..., "layout") no projeto,
 * e não refresh() (que atualizaria só a página atual).
 */

type Result = { error?: string };

async function call(
  organizationId: string,
  projectId: string,
  incidentId: string,
  action: "status" | "assignee" | "severity" | "comments",
  method: "POST" | "PUT",
  body: unknown,
): Promise<Result> {
  try {
    await api<IncidentDetail>(
      `/api/organizations/${organizationId}/projects/${projectId}/incidents/${incidentId}/${action}`,
      { method, body },
    );
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
  revalidatePath(`/o/${organizationId}/projects/${projectId}`, "layout");
  return {};
}

export async function changeIncidentStatus(
  organizationId: string,
  projectId: string,
  incidentId: string,
  input: { status: IncidentStatus; note: string; rootCause: string; resolutionSummary: string },
): Promise<Result> {
  const resolving = input.status === "RESOLVED";
  return call(organizationId, projectId, incidentId, "status", "POST", {
    status: input.status,
    note: input.note.trim() || undefined,
    // Causa raiz e resumo só fazem sentido ao resolver: não mandamos lixo de um rascunho anterior.
    rootCause: resolving ? input.rootCause.trim() : undefined,
    resolutionSummary: resolving ? input.resolutionSummary.trim() : undefined,
  });
}

export async function assignIncident(organizationId: string, projectId: string, incidentId: string, userId: string | null) {
  return call(organizationId, projectId, incidentId, "assignee", "PUT", { userId });
}

export async function changeIncidentSeverity(organizationId: string, projectId: string, incidentId: string, severity: Severity) {
  return call(organizationId, projectId, incidentId, "severity", "PUT", { severity });
}

export async function commentIncident(organizationId: string, projectId: string, incidentId: string, note: string) {
  if (!note.trim()) return { error: "Escreva o comentário." };
  return call(organizationId, projectId, incidentId, "comments", "POST", { note: note.trim() });
}
