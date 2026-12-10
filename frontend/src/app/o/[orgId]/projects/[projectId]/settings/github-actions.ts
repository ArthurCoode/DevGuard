"use server";

import { refresh } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { z } from "zod";
import { ApiError, api, errorMessage } from "@/lib/api";
import type { GitHubIntegration, SavedGitHubIntegration } from "@/lib/types";

export type GitHubState = {
  error?: string;
  fieldErrors?: Record<string, string>;
  values?: Record<string, string>;
  integration?: GitHubIntegration;
  /** Só vem ao criar ou girar: a única vez que o segredo aparece. */
  secret?: string;
};

const schema = z.object({
  repository: z
    .string()
    .trim()
    .min(1, "Informe o repositório.")
    .max(200)
    .regex(/^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/, "Use o formato dono/repositorio, ex.: minha-empresa/loja."),
});

function path(organizationId: string, projectId: string) {
  return `/api/organizations/${organizationId}/projects/${projectId}/github`;
}

export async function saveGitHubIntegration(
  organizationId: string,
  projectId: string,
  _previous: GitHubState,
  formData: FormData,
): Promise<GitHubState> {
  const repository = String(formData.get("repository") ?? "");
  const token = String(formData.get("accessToken") ?? "").trim();
  const removeToken = formData.get("removeToken") === "on";
  const values = { repository };

  const parsed = schema.safeParse({ repository });
  if (!parsed.success) {
    return { fieldErrors: { repository: parsed.error.issues[0]?.message ?? "Repositório inválido." }, values };
  }
  // null mantém o token atual; "" remove. O token digitado nunca volta para o formulário.
  const accessToken = removeToken ? "" : token || null;

  try {
    const saved = await api<SavedGitHubIntegration>(path(organizationId, projectId), {
      method: "PUT",
      body: { repository: parsed.data.repository, accessToken },
    });
    refresh();
    return { integration: saved.integration, secret: saved.webhookSecret ?? undefined };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && error.status === 400) {
      return { fieldErrors: { repository: error.message }, values };
    }
    return { error: errorMessage(error), values };
  }
}

export async function rotateGitHubSecret(organizationId: string, projectId: string): Promise<GitHubState> {
  try {
    const saved = await api<SavedGitHubIntegration>(`${path(organizationId, projectId)}/rotate-secret`, { method: "POST" });
    refresh();
    return { integration: saved.integration, secret: saved.webhookSecret ?? undefined };
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}

export async function deleteGitHubIntegration(organizationId: string, projectId: string): Promise<GitHubState> {
  try {
    await api(path(organizationId, projectId), { method: "DELETE" });
    refresh();
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}
