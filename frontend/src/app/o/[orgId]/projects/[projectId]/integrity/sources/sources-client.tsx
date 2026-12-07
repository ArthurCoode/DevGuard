"use client";

import { useActionState, useState, useTransition } from "react";
import { Database, Eye, FileSpreadsheet, PlugZap, Trash2, Upload, X } from "lucide-react";
import { Alert, Button, Card, Field, SelectField, cn } from "@/components/ui";
import type { ConnectionTest, CsvPreview, SourceType } from "@/lib/types";
import {
  createPostgresSource,
  deleteSource,
  previewSource,
  testSource,
  uploadCsvSource,
  type SourceFormState,
} from "./actions";

type Environment = { id: string; name: string };

/** Duas abas: o formulário de banco e o de arquivo têm campos bem diferentes. */
export function NewSourceForms({
  organizationId,
  projectId,
  environments,
}: {
  organizationId: string;
  projectId: string;
  environments: Environment[];
}) {
  const [open, setOpen] = useState<SourceType | null>(null);

  return (
    <Card className="p-4">
      <div className="flex flex-wrap items-center gap-2">
        <p className="mr-auto text-sm font-medium">Nova fonte de dados</p>
        <Button variant={open === "POSTGRESQL" ? "primary" : "secondary"} onClick={() => setOpen(open === "POSTGRESQL" ? null : "POSTGRESQL")}>
          <Database className="h-4 w-4" /> Banco PostgreSQL
        </Button>
        <Button variant={open === "CSV" ? "primary" : "secondary"} onClick={() => setOpen(open === "CSV" ? null : "CSV")}>
          <FileSpreadsheet className="h-4 w-4" /> Arquivo CSV
        </Button>
      </div>
      {open === "POSTGRESQL" ? (
        <PostgresForm organizationId={organizationId} projectId={projectId} environments={environments} onDone={() => setOpen(null)} />
      ) : null}
      {open === "CSV" ? (
        <CsvForm organizationId={organizationId} projectId={projectId} environments={environments} onDone={() => setOpen(null)} />
      ) : null}
    </Card>
  );
}

function EnvironmentSelect({ environments, defaultValue, error }: { environments: Environment[]; defaultValue?: string; error?: string }) {
  const production = environments.find((environment) => environment.name.toLowerCase() === "production");
  return (
    <SelectField label="Ambiente" name="environmentId" defaultValue={defaultValue || production?.id} error={error}>
      {environments.map((environment) => (
        <option key={environment.id} value={environment.id}>
          {environment.name}
        </option>
      ))}
    </SelectField>
  );
}

function PostgresForm({
  organizationId,
  projectId,
  environments,
  onDone,
}: {
  organizationId: string;
  projectId: string;
  environments: Environment[];
  onDone: () => void;
}) {
  const [state, formAction, pending] = useActionState<SourceFormState, FormData>(
    async (previous, formData) => {
      const next = await createPostgresSource(organizationId, projectId, previous, formData);
      if (next.createdAt) onDone();
      return next;
    },
    {},
  );
  const errors = state.fieldErrors ?? {};
  const values = state.values ?? {};

  return (
    <form action={formAction} className="mt-4 flex flex-col gap-3 border-t border-line pt-4" noValidate>
      {state.error ? <Alert>{state.error}</Alert> : null}
      <div className="grid gap-3 md:grid-cols-2">
        <Field label="Nome" name="name" placeholder="ERP - produção" defaultValue={values.name} error={errors.name} maxLength={120} />
        <EnvironmentSelect environments={environments} defaultValue={values.environmentId} error={errors.environmentId} />
      </div>
      <div className="grid gap-3 md:grid-cols-[2fr_0.7fr_1.3fr]">
        <Field label="Host" name="host" placeholder="db.empresa.com" defaultValue={values.host} error={errors.host} autoComplete="off" />
        <Field label="Porta" name="port" type="number" defaultValue={values.port || "5432"} error={errors.port} />
        <Field label="Banco" name="database" placeholder="erp" defaultValue={values.database} error={errors.database} />
      </div>
      <div className="grid gap-3 md:grid-cols-[1.3fr_1.3fr_1fr]">
        <Field label="Usuário" name="username" placeholder="devguard_leitura" defaultValue={values.username} error={errors.username} autoComplete="off" />
        {/* new-password: impede o navegador de preencher com a SUA senha salva da DevGuard. */}
        <Field label="Senha" name="password" type="password" error={errors.password} autoComplete="new-password" />
        <SelectField label="SSL" name="sslMode" defaultValue={values.sslMode || "require"} error={errors.sslMode}>
          <option value="require">require (recomendado)</option>
          <option value="prefer">prefer</option>
          <option value="disable">disable</option>
        </SelectField>
      </div>
      <div className="flex items-center justify-between gap-3">
        <p className="text-xs text-faint">Depois de salvar, use &quot;Testar conexão&quot; para conferir acesso e tabelas.</p>
        <Button type="submit" disabled={pending}>
          {pending ? "Salvando..." : "Salvar fonte"}
        </Button>
      </div>
    </form>
  );
}

function CsvForm({
  organizationId,
  projectId,
  environments,
  onDone,
}: {
  organizationId: string;
  projectId: string;
  environments: Environment[];
  onDone: () => void;
}) {
  const [state, formAction, pending] = useActionState<SourceFormState, FormData>(
    async (previous, formData) => {
      const next = await uploadCsvSource(organizationId, projectId, previous, formData);
      if (next.createdAt) onDone();
      return next;
    },
    {},
  );
  const errors = state.fieldErrors ?? {};

  return (
    <form action={formAction} className="mt-4 flex flex-col gap-3 border-t border-line pt-4" noValidate>
      {state.error ? <Alert>{state.error}</Alert> : null}
      <div className="grid gap-3 md:grid-cols-2">
        <Field label="Nome" name="name" placeholder="Exportação do ERP" defaultValue={state.values?.name} error={errors.name} maxLength={120} />
        <EnvironmentSelect environments={environments} defaultValue={state.values?.environmentId} error={errors.environmentId} />
      </div>
      <Field
        label="Arquivo"
        name="file"
        type="file"
        accept=".csv,text/csv"
        error={errors.file}
        hint="Até 10 MB e 50 mil linhas. Separador ; ou , (detectado sozinho), com cabeçalho na 1ª linha."
        className="[&_input]:h-auto [&_input]:py-2"
      />
      <div className="flex justify-end">
        <Button type="submit" disabled={pending}>
          <Upload className="h-4 w-4" /> {pending ? "Importando..." : "Importar CSV"}
        </Button>
      </div>
    </form>
  );
}

/**
 * Ações de cada fonte. O resultado do teste aparece no próprio cartão
 * (versão do servidor, latência e as tabelas que o usuário consegue ler).
 */
export function SourceActions({
  organizationId,
  projectId,
  source,
  canManage,
  canPreview,
}: {
  organizationId: string;
  projectId: string;
  source: { id: string; name: string; type: SourceType };
  canManage: boolean;
  canPreview: boolean;
}) {
  const [pending, startTransition] = useTransition();
  const [test, setTest] = useState<ConnectionTest>();
  const [preview, setPreview] = useState<CsvPreview>();
  const [error, setError] = useState<string>();
  const [confirming, setConfirming] = useState(false);

  const run = <T,>(action: () => Promise<T & { error?: string }>, onOk: (result: T) => void) =>
    startTransition(async () => {
      const result = await action();
      setError(result.error);
      if (!result.error) onOk(result);
    });

  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-wrap items-center gap-1.5">
        {source.type === "POSTGRESQL" && canManage ? (
          <Button
            variant="secondary"
            className="h-8 text-xs"
            disabled={pending}
            onClick={() => run(() => testSource(organizationId, projectId, source.id), (r) => setTest(r.result))}
          >
            <PlugZap className="h-3.5 w-3.5" /> {pending ? "Testando..." : "Testar conexão"}
          </Button>
        ) : null}
        {source.type === "CSV" && canPreview ? (
          <Button
            variant="secondary"
            className="h-8 text-xs"
            disabled={pending}
            onClick={() =>
              preview ? setPreview(undefined) : run(() => previewSource(organizationId, projectId, source.id), (r) => setPreview(r.preview))
            }
          >
            <Eye className="h-3.5 w-3.5" /> {preview ? "Fechar prévia" : "Prévia"}
          </Button>
        ) : null}
        {canManage ? (
          confirming ? (
            <span className="ml-auto inline-flex items-center gap-1.5">
              <Button
                variant="danger"
                className="h-8 text-xs"
                disabled={pending}
                onClick={() => run(() => deleteSource(organizationId, projectId, source.id), () => setConfirming(false))}
              >
                Excluir {source.name}
              </Button>
              <Button variant="ghost" className="h-8 text-xs" onClick={() => setConfirming(false)}>
                <X className="h-3.5 w-3.5" />
              </Button>
            </span>
          ) : (
            <Button variant="ghost" className="ml-auto h-8 text-xs" aria-label={`Excluir ${source.name}`} onClick={() => setConfirming(true)}>
              <Trash2 className="h-3.5 w-3.5" />
            </Button>
          )
        ) : null}
      </div>

      {error ? <p className="text-xs text-danger">{error}</p> : null}

      {test ? (
        <div
          className={cn(
            "rounded-md border px-2.5 py-2 text-xs",
            test.ok ? "border-success/30 bg-success/5" : "border-danger/30 bg-danger/5 text-danger",
          )}
          role="status"
        >
          {test.ok ? (
            <>
              <p className="text-success">
                Conectado · PostgreSQL {test.serverVersion} · {test.latencyMs} ms
              </p>
              <p className="mt-1 text-muted">
                {test.tables.length} {test.tables.length === 1 ? "tabela legível" : "tabelas legíveis"}
                {test.tables.length > 0 ? ": " : ""}
                <span className="font-mono">{test.tables.slice(0, 8).join(", ")}</span>
                {test.tables.length > 8 ? "…" : ""}
              </p>
            </>
          ) : (
            test.error
          )}
        </div>
      ) : null}

      {preview ? (
        <div className="max-h-64 overflow-auto rounded-md border border-line">
          <table className="w-full text-xs">
            <thead className="sticky top-0 bg-surface-2 text-left">
              <tr>
                {preview.columns.map((column) => (
                  <th key={column} className="px-2 py-1 font-medium">
                    {column}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody className="font-mono">
              {preview.rows.map((row, index) => (
                <tr key={index} className="border-t border-line">
                  {preview.columns.map((column) => (
                    <td key={column} className="whitespace-nowrap px-2 py-1">
                      {row[column]}
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
          <p className="border-t border-line px-2 py-1 text-[11px] text-faint">
            Mostrando {preview.rows.length} de {preview.totalRows.toLocaleString("pt-BR")} linhas
          </p>
        </div>
      ) : null}
    </div>
  );
}
