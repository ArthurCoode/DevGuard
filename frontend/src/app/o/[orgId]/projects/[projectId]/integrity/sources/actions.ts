"use server";

import { unstable_rethrow } from "next/navigation";
import { z } from "zod";
import { revalidateIntegrity } from "@/lib/revalidate";
import { ApiError, api, errorMessage } from "@/lib/api";
import type { ConnectionTest, CsvPreview, DataSource } from "@/lib/types";

export type SourceFormState = {
  error?: string;
  fieldErrors?: Record<string, string>;
  /** Valores digitados, para o formulário não "esvaziar" quando dá erro. NUNCA inclui a senha. */
  values?: Record<string, string>;
  createdAt?: number;
};

const sourcesPath = (organizationId: string, projectId: string) =>
  `/api/organizations/${organizationId}/projects/${projectId}/data-sources`;

/** Mesmas regras do backend (DataSourceDtos): falha aqui = resposta imediata, sem ida à API. */
const postgresSchema = z.object({
  name: z.string().trim().min(1, "Dê um nome para a fonte.").max(120),
  environmentId: z.string().min(1, "Escolha o ambiente."),
  host: z
    .string()
    .trim()
    .min(1, "Informe o host.")
    .regex(/^[A-Za-z0-9.:\-[\]]{1,255}$/, "Só o endereço (ex.: db.empresa.com), sem http:// nem barra."),
  port: z.coerce.number({ error: "Porta inválida." }).int().min(1, "Porta inválida.").max(65535, "Porta inválida."),
  database: z.string().trim().min(1, "Informe o banco.").regex(/^[A-Za-z0-9_.-]{1,63}$/, "Use letras, números, _ . -"),
  username: z.string().trim().min(1, "Informe o usuário.").max(120),
  password: z.string().min(1, "Informe a senha.").max(500),
  sslMode: z.enum(["disable", "prefer", "require"]),
});

export async function createPostgresSource(
  organizationId: string,
  projectId: string,
  _previous: SourceFormState,
  formData: FormData,
): Promise<SourceFormState> {
  const raw = Object.fromEntries(
    ["name", "environmentId", "host", "port", "database", "username", "password", "sslMode"].map((key) => [
      key,
      String(formData.get(key) ?? ""),
    ]),
  );
  // A senha volta vazia de propósito: devolver o segredo ao navegador é desnecessário e arriscado.
  const values = { ...raw, password: "" };

  const parsed = postgresSchema.safeParse(raw);
  if (!parsed.success) {
    const fieldErrors: Record<string, string> = {};
    for (const issue of parsed.error.issues) fieldErrors[String(issue.path[0])] ??= issue.message;
    return { fieldErrors, values };
  }
  try {
    await api<DataSource>(sourcesPath(organizationId, projectId), { method: "POST", body: parsed.data });
  } catch (error) {
    unstable_rethrow(error);
    return apiFailure(error, values);
  }
  revalidateIntegrity(organizationId, projectId);
  return { createdAt: Date.now() };
}

const MAX_CSV_BYTES = 10 * 1024 * 1024;

/**
 * O arquivo passa pelo servidor do Next e segue para a API em multipart.
 * Por que não mandar do navegador direto para a API? Porque o token fica
 * num cookie httpOnly que só o servidor do Next lê — o navegador nunca
 * tem acesso a ele (é o que protege a sessão contra XSS).
 */
export async function uploadCsvSource(
  organizationId: string,
  projectId: string,
  _previous: SourceFormState,
  formData: FormData,
): Promise<SourceFormState> {
  const name = String(formData.get("name") ?? "").trim();
  const environmentId = String(formData.get("environmentId") ?? "");
  const file = formData.get("file");
  const values = { name, environmentId };

  const fieldErrors: Record<string, string> = {};
  if (!name) fieldErrors.name = "Dê um nome para a fonte.";
  if (!environmentId) fieldErrors.environmentId = "Escolha o ambiente.";
  if (!(file instanceof File) || file.size === 0) fieldErrors.file = "Escolha um arquivo .csv.";
  else if (file.size > MAX_CSV_BYTES) fieldErrors.file = "O arquivo passa de 10 MB.";
  else if (!file.name.toLowerCase().endsWith(".csv")) fieldErrors.file = "Envie um arquivo .csv (no Excel: Salvar como > CSV).";
  if (Object.keys(fieldErrors).length > 0) return { fieldErrors, values };

  const form = new FormData();
  form.set("name", name);
  form.set("environmentId", environmentId);
  form.set("file", file as File);
  try {
    await api<DataSource>(`${sourcesPath(organizationId, projectId)}/csv`, { method: "POST", form });
  } catch (error) {
    unstable_rethrow(error);
    return apiFailure(error, values, "file");
  }
  revalidateIntegrity(organizationId, projectId);
  return { createdAt: Date.now() };
}

export async function testSource(
  organizationId: string,
  projectId: string,
  sourceId: string,
): Promise<{ result?: ConnectionTest; error?: string }> {
  try {
    const result = await api<ConnectionTest>(`${sourcesPath(organizationId, projectId)}/${sourceId}/test`, {
      method: "POST",
      body: {},
    });
    revalidateIntegrity(organizationId, projectId);
    return { result };
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}

export async function previewSource(
  organizationId: string,
  projectId: string,
  sourceId: string,
): Promise<{ preview?: CsvPreview; error?: string }> {
  try {
    return { preview: await api<CsvPreview>(`${sourcesPath(organizationId, projectId)}/${sourceId}/preview`) };
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}

export async function deleteSource(organizationId: string, projectId: string, sourceId: string): Promise<{ error?: string }> {
  try {
    await api(`${sourcesPath(organizationId, projectId)}/${sourceId}`, { method: "DELETE" });
    revalidateIntegrity(organizationId, projectId);
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}

/** 409 (nome repetido) e erros de campo da API viram erro no campo certo. */
function apiFailure(error: unknown, values: Record<string, string>, fallbackField = "name"): SourceFormState {
  if (error instanceof ApiError) {
    if (Object.keys(error.fieldErrors).length > 0) return { fieldErrors: error.fieldErrors, values };
    if (error.status === 409) return { fieldErrors: { name: error.message }, values };
    if (error.status === 400 || error.status === 413) return { fieldErrors: { [fallbackField]: error.message }, values };
  }
  return { error: errorMessage(error), values };
}
