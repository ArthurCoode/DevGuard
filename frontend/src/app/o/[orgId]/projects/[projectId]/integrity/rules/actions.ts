"use server";

import { redirect, unstable_rethrow } from "next/navigation";
import { z } from "zod";
import { revalidateIntegrity } from "@/lib/revalidate";
import { ApiError, api, errorMessage } from "@/lib/api";
import type { IntegrityRule, IntegrityRun } from "@/lib/types";

export type RuleFormState = { error?: string; fieldErrors?: Record<string, string> };

const rulesPath = (organizationId: string, projectId: string) =>
  `/api/organizations/${organizationId}/projects/${projectId}/integrity-rules`;

const transform = z.enum(["NONE", "LOWERCASE", "UPPERCASE", "DIGITS_ONLY"]);
const column = z.string().trim().min(1, "Escolha a coluna.").max(120);

/**
 * O formulário de regra tem estrutura aninhada (lados, chave, lista de
 * comparações, mapa de status). Em vez de achatar tudo em dezenas de campos
 * do FormData e remontar aqui, o cliente envia UM campo "payload" com o JSON
 * pronto — e aqui ele é VALIDADO de novo com zod. Validar no servidor é
 * obrigatório: o navegador pode mandar qualquer coisa.
 */
const ruleSchema = z.object({
  name: z.string().trim().min(1, "Dê um nome para a regra.").max(120),
  description: z.string().trim().max(500).optional(),
  left: z.object({ sourceId: z.string().min(1, "Escolha a fonte A."), table: z.string().trim().max(200).optional() }),
  right: z.object({ sourceId: z.string().min(1, "Escolha a fonte B."), table: z.string().trim().max(200).optional() }),
  key: z.object({ left: column, right: column, transform }),
  checks: z.object({ missingInRight: z.boolean(), missingInLeft: z.boolean(), duplicates: z.boolean() }),
  comparisons: z
    .array(
      z.object({
        left: column,
        right: column,
        type: z.enum(["TEXT", "NUMBER", "DATE", "STATUS"]),
        transform,
        tolerance: z.number().min(0, "Tolerância não pode ser negativa.").nullable().optional(),
        toleranceMinutes: z.number().int().min(0).max(10080, "Máximo 7 dias.").nullable().optional(),
        statusMap: z.record(z.string(), z.string()).nullable().optional(),
      }),
    )
    .max(30, "No máximo 30 comparações."),
  frequencyMinutes: z.number().int().min(5).max(10080),
  timeZone: z.string().min(1),
  enabled: z.boolean(),
});

export async function saveIntegrityRule(
  organizationId: string,
  projectId: string,
  ruleId: string | null,
  _previous: RuleFormState,
  formData: FormData,
): Promise<RuleFormState> {
  let payload: unknown;
  try {
    payload = JSON.parse(String(formData.get("payload") ?? ""));
  } catch {
    return { error: "Formulário inválido. Recarregue a página." };
  }
  const parsed = ruleSchema.safeParse(payload);
  if (!parsed.success) {
    const fieldErrors: Record<string, string> = {};
    // ["comparisons", 1, "left"] -> "comparisons.1.left": o formulário sabe onde mostrar.
    for (const issue of parsed.error.issues) fieldErrors[issue.path.join(".")] ??= issue.message;
    return { fieldErrors };
  }

  const data = parsed.data;
  const body = {
    ...data,
    description: data.description || undefined,
    left: { sourceId: data.left.sourceId, table: data.left.table || undefined },
    right: { sourceId: data.right.sourceId, table: data.right.table || undefined },
  };

  let saved: IntegrityRule;
  try {
    saved = await api<IntegrityRule>(ruleId ? `${rulesPath(organizationId, projectId)}/${ruleId}` : rulesPath(organizationId, projectId), {
      method: ruleId ? "PUT" : "POST",
      body,
    });
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && error.status === 409) return { fieldErrors: { name: error.message } };
    // O backend junta TODOS os problemas numa mensagem (fonte, tabela, colunas): mostramos inteira.
    return { error: errorMessage(error) };
  }
  revalidateIntegrity(organizationId, projectId); // a lista de regras pode estar no cache do navegador
  redirect(`/o/${organizationId}/projects/${projectId}/integrity/rules/${saved.id}`);
}

/** O PUT da API recebe a regra inteira: lemos a atual e reenviamos com enabled invertido. */
export async function toggleIntegrityRule(organizationId: string, projectId: string, ruleId: string): Promise<{ error?: string }> {
  const path = `${rulesPath(organizationId, projectId)}/${ruleId}`;
  try {
    const rule = await api<IntegrityRule>(path);
    await api(path, {
      method: "PUT",
      body: {
        name: rule.name,
        description: rule.description ?? undefined,
        left: { sourceId: rule.left.source.id, table: rule.left.table ?? undefined },
        right: { sourceId: rule.right.source.id, table: rule.right.table ?? undefined },
        key: rule.spec.key,
        checks: rule.spec.checks,
        comparisons: rule.spec.comparisons,
        timeZone: rule.spec.timeZone,
        frequencyMinutes: rule.frequencyMinutes,
        enabled: !rule.enabled,
      },
    });
    revalidateIntegrity(organizationId, projectId);
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}

/**
 * "Executar agora": a API roda na hora e devolve a execução já terminada.
 * revalidateIntegrity atualiza esta página E as outras da seção (divergências, lista de regras).
 */
export async function runIntegrityRule(
  organizationId: string,
  projectId: string,
  ruleId: string,
): Promise<{ run?: IntegrityRun; error?: string }> {
  try {
    const run = await api<IntegrityRun>(`${rulesPath(organizationId, projectId)}/${ruleId}/run`, { method: "POST", body: {} });
    revalidateIntegrity(organizationId, projectId);
    return { run };
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}

export async function deleteIntegrityRule(organizationId: string, projectId: string, ruleId: string): Promise<{ error?: string }> {
  try {
    await api(`${rulesPath(organizationId, projectId)}/${ruleId}`, { method: "DELETE" });
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
  revalidateIntegrity(organizationId, projectId);
  redirect(`/o/${organizationId}/projects/${projectId}/integrity/rules`);
}
