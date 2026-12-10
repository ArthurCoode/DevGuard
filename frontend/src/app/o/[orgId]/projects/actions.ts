"use server";

import { redirect, unstable_rethrow } from "next/navigation";
import { refresh } from "next/cache";
import { z } from "zod";
import { ApiError, api, errorMessage } from "@/lib/api";
import type { CreatedApiKey, Project } from "@/lib/types";

/** A permissão é decidida pela API (403), não aqui: estas funções podem ser chamadas por qualquer POST. */

export type ActionState = {
  error?: string;
  fieldErrors?: Record<string, string>;
  /** O React 19 limpa o formulário quando a action termina: devolve o que foi digitado para reaparecer em caso de erro. */
  values?: Record<string, string>;
};

const projectSchema = z.object({
  name: z.string().trim().min(1, "Informe o nome do projeto.").max(120),
  description: z.string().trim().max(2000).optional(),
});

export async function createProject(organizationId: string, _previous: ActionState, formData: FormData): Promise<ActionState> {
  const values = { name: String(formData.get("name") ?? ""), description: String(formData.get("description") ?? "") };
  const parsed = projectSchema.safeParse({ name: values.name, description: values.description || undefined });
  if (!parsed.success) {
    return { fieldErrors: { name: parsed.error.issues[0]?.message ?? "Dados inválidos." }, values };
  }

  let project: Project;
  try {
    project = await api<Project>(`/api/organizations/${organizationId}/projects`, { method: "POST", body: parsed.data });
  } catch (error) {
    // Sessão expirada: api() chamou redirect(), que lança uma exceção especial; unstable_rethrow a devolve ao Next
    // em vez de ela virar mensagem de erro no formulário.
    unstable_rethrow(error);
    if (error instanceof ApiError && error.status === 409) {
      return { fieldErrors: { name: error.message }, values };
    }
    return { error: errorMessage(error), values };
  }
  redirect(`/o/${organizationId}/projects/${project.id}`);
}

export type ApiKeyState = ActionState & {
  created?: CreatedApiKey;
};

export async function createApiKey(
  organizationId: string,
  projectId: string,
  _previous: ApiKeyState,
  formData: FormData,
): Promise<ApiKeyState> {
  const name = String(formData.get("name") ?? "").trim();
  if (!name || name.length > 80) {
    return { fieldErrors: { name: "Dê um nome para a chave (até 80 caracteres), ex.: backend-producao." }, values: { name } };
  }

  try {
    const created = await api<CreatedApiKey>(
      `/api/organizations/${organizationId}/projects/${projectId}/api-keys`,
      { method: "POST", body: { name } },
    );
    // refresh(): re-renderiza a página atual com dados novos.
    refresh();
    // A chave completa volta só agora, uma única vez.
    return { created };
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error), values: { name } };
  }
}

export async function revokeApiKey(organizationId: string, projectId: string, keyId: string): Promise<ActionState> {
  try {
    await api(`/api/organizations/${organizationId}/projects/${projectId}/api-keys/${keyId}`, { method: "DELETE" });
    refresh();
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}
