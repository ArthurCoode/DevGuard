"use server";

import { redirect, unstable_rethrow } from "next/navigation";
import { refresh } from "next/cache";
import { z } from "zod";
import { ApiError, api, errorMessage } from "@/lib/api";
import type { Sequence } from "@/lib/types";

export type SequenceFormState = {
  error?: string;
  fieldErrors?: Record<string, string>;
};

const UNIT_SECONDS = { s: 1, min: 60, h: 3600 } as const;
const MAX_SECONDS = 7 * 24 * 3600; // mesmo limite do backend (7 dias)
const EVENT_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:-]*$/;

/*
 * As etapas chegam como LISTAS paralelas no FormData: vários campos com o
 * mesmo nome (stepEvent, stepAmount, stepUnit), um por etapa, na ordem da
 * tela. formData.getAll() devolve todos, na mesma ordem.
 */
function parseSteps(formData: FormData) {
  const events = formData.getAll("stepEvent").map((value) => String(value).trim());
  const amounts = formData.getAll("stepAmount").map((value) => String(value));
  const units = formData.getAll("stepUnit").map((value) => String(value) as keyof typeof UNIT_SECONDS);
  return events.map((event, index) => ({
    event,
    // A 1ª etapa é o gatilho: não tem prazo.
    withinSeconds: index === 0 ? undefined : Math.round(Number(amounts[index]) * (UNIT_SECONDS[units[index]] ?? 1)),
  }));
}

const sequenceSchema = z.object({
  name: z.string().trim().min(1, "Dê um nome para o fluxo.").max(120),
  enabled: z.boolean(),
  steps: z
    .array(
      z.object({
        event: z
          .string()
          .min(1, "Informe o nome do evento.")
          .max(200)
          .regex(EVENT_PATTERN, "Use letras, números e . _ : - (ex.: order.created)."),
        withinSeconds: z
          .number({ error: "Informe o prazo." })
          .int()
          .min(1, "O prazo precisa ser maior que zero.")
          .max(MAX_SECONDS, "Prazo máximo: 7 dias.")
          .optional(),
      }),
    )
    .min(2, "Um fluxo precisa de pelo menos 2 etapas: a primeira (que começa o fluxo) e o que deve vir depois.")
    .max(20, "No máximo 20 etapas."),
});

export async function saveSequence(
  organizationId: string,
  projectId: string,
  sequenceId: string | null,
  _previous: SequenceFormState,
  formData: FormData,
): Promise<SequenceFormState> {
  const steps = parseSteps(formData);
  const parsed = sequenceSchema.safeParse({
    name: formData.get("name"),
    enabled: formData.get("enabled") === "on",
    steps,
  });

  if (!parsed.success) {
    const fieldErrors: Record<string, string> = {};
    for (const issue of parsed.error.issues) {
      // path vira chave: ["steps", 2, "event"] -> "steps.2.event"
      fieldErrors[issue.path.join(".") || "form"] ??= issue.message;
    }
    return { fieldErrors };
  }

  const duplicated = parsed.data.steps.findIndex(
    (step, index) => parsed.data.steps.findIndex((other) => other.event === step.event) !== index,
  );
  if (duplicated >= 0) {
    return { fieldErrors: { [`steps.${duplicated}.event`]: "Este evento já aparece em outra etapa." } };
  }

  const base = `/api/organizations/${organizationId}/projects/${projectId}/sequences`;
  try {
    await api<Sequence>(sequenceId ? `${base}/${sequenceId}` : base, {
      method: sequenceId ? "PUT" : "POST",
      body: parsed.data,
    });
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && error.status === 409) {
      return { error: error.message };
    }
    return { error: errorMessage(error) };
  }
  redirect(`/o/${organizationId}/projects/${projectId}/sequences`);
}

/** Pausar/reativar. O PUT da API recebe a sequência INTEIRA, então lemos a atual e reenviamos. */
export async function toggleSequence(organizationId: string, projectId: string, sequenceId: string): Promise<{ error?: string }> {
  const path = `/api/organizations/${organizationId}/projects/${projectId}/sequences/${sequenceId}`;
  try {
    const current = await api<Sequence>(path);
    await api(path, {
      method: "PUT",
      body: {
        name: current.name,
        enabled: !current.enabled,
        steps: current.steps.map((step) => ({
          event: step.event,
          withinSeconds: step.position === 1 ? undefined : step.withinSeconds,
        })),
      },
    });
    refresh();
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}

export async function deleteSequence(organizationId: string, projectId: string, sequenceId: string): Promise<{ error?: string }> {
  try {
    await api(`/api/organizations/${organizationId}/projects/${projectId}/sequences/${sequenceId}`, { method: "DELETE" });
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
  redirect(`/o/${organizationId}/projects/${projectId}/sequences`);
}
