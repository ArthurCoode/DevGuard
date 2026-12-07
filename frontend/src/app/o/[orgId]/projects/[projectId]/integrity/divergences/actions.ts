"use server";

import { unstable_rethrow } from "next/navigation";
import { revalidateIntegrity } from "@/lib/revalidate";
import { api, errorMessage } from "@/lib/api";
import type { DivergenceDetail, DivergenceStatus, Severity } from "@/lib/types";

/**
 * Ações humanas sobre uma divergência. Cada uma é um endpoint próprio na API
 * (status, responsável, gravidade, comentário) e devolve o detalhe atualizado.
 * Aqui só repassamos e invalidamos a seção (revalidateIntegrity): o detalhe,
 * a lista e o resumo passam a mostrar a mudança.
 */

type Result = { error?: string };

const divergencePath = (organizationId: string, projectId: string, divergenceId: string) =>
  `/api/organizations/${organizationId}/projects/${projectId}/divergences/${divergenceId}`;

async function call(
  organizationId: string,
  projectId: string,
  divergenceId: string,
  action: string,
  method: "POST" | "PUT",
  body: unknown,
): Promise<Result> {
  try {
    await api<DivergenceDetail>(`${divergencePath(organizationId, projectId, divergenceId)}/${action}`, { method, body });
    revalidateIntegrity(organizationId, projectId);
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}

export async function changeDivergenceStatus(
  organizationId: string,
  projectId: string,
  divergenceId: string,
  status: DivergenceStatus,
  note: string,
): Promise<Result> {
  return call(organizationId, projectId, divergenceId, "status", "POST", {
    status,
    note: note.trim() || undefined,
  });
}

export async function assignDivergence(
  organizationId: string,
  projectId: string,
  divergenceId: string,
  userId: string | null,
): Promise<Result> {
  return call(organizationId, projectId, divergenceId, "assignee", "PUT", { userId });
}

export async function changeDivergenceSeverity(
  organizationId: string,
  projectId: string,
  divergenceId: string,
  severity: Severity,
): Promise<Result> {
  return call(organizationId, projectId, divergenceId, "severity", "PUT", { severity });
}

export async function commentDivergence(
  organizationId: string,
  projectId: string,
  divergenceId: string,
  note: string,
): Promise<Result> {
  if (!note.trim()) return { error: "Escreva o comentário." };
  return call(organizationId, projectId, divergenceId, "comments", "POST", { note: note.trim() });
}
