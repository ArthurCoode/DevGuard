"use server";

import { refresh } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { z } from "zod";
import { ApiError, api, errorMessage } from "@/lib/api";
import type { AlertRule } from "@/lib/types";

export type RuleFormState = {
  error?: string;
  fieldErrors?: Record<string, string>;
  values?: Record<string, string>;
  /** Muda a cada criação bem-sucedida: o formulário usa como key para se limpar. */
  createdAt?: number;
};

const ruleSchema = z.object({
  name: z.string().trim().min(1, "Dê um nome para a regra.").max(120),
  type: z.enum(["OPERATIONS_STALLED", "FAILURE_SPIKE", "REJECTED_EVENTS", "NO_EVENTS"], { error: "Escolha o tipo." }),
  threshold: z.coerce.number().int().min(1, "Mínimo 1.").max(1_000_000).optional(),
  windowMinutes: z.coerce
    .number({ error: "Informe a janela em minutos." })
    .int()
    .min(1, "Mínimo 1 minuto.")
    .max(1440, "Máximo 1440 minutos (24 h)."),
});

export async function createAlertRule(
  organizationId: string,
  projectId: string,
  _previous: RuleFormState,
  formData: FormData,
): Promise<RuleFormState> {
  const values = {
    name: String(formData.get("name") ?? ""),
    type: String(formData.get("type") ?? ""),
    threshold: String(formData.get("threshold") ?? ""),
    windowMinutes: String(formData.get("windowMinutes") ?? ""),
  };
  const parsed = ruleSchema.safeParse({
    ...values,
    // "Nenhum evento" não usa limiar: não mandamos o campo.
    threshold: values.type === "NO_EVENTS" || values.threshold === "" ? undefined : values.threshold,
  });
  if (!parsed.success) {
    const fieldErrors: Record<string, string> = {};
    for (const issue of parsed.error.issues) fieldErrors[String(issue.path[0])] ??= issue.message;
    return { fieldErrors, values };
  }

  try {
    await api<AlertRule>(`/api/organizations/${organizationId}/projects/${projectId}/alert-rules`, {
      method: "POST",
      body: parsed.data,
    });
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && error.status === 409) {
      return { fieldErrors: { name: error.message }, values };
    }
    return { error: errorMessage(error), values };
  }
  refresh();
  return { createdAt: Date.now() };
}

/** Pausar/reativar. O PUT recebe a regra inteira (exceto o tipo, que não muda). */
export async function toggleAlertRule(organizationId: string, projectId: string, rule: AlertRule): Promise<{ error?: string }> {
  try {
    await api(`/api/organizations/${organizationId}/projects/${projectId}/alert-rules/${rule.id}`, {
      method: "PUT",
      body: { name: rule.name, threshold: rule.threshold, windowMinutes: rule.windowMinutes, enabled: !rule.enabled },
    });
    refresh();
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}

export async function deleteAlertRule(organizationId: string, projectId: string, ruleId: string): Promise<{ error?: string }> {
  try {
    await api(`/api/organizations/${organizationId}/projects/${projectId}/alert-rules/${ruleId}`, { method: "DELETE" });
    refresh();
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}
