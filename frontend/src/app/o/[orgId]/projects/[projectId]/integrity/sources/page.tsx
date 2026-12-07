import type { Metadata } from "next";
import { Suspense } from "react";
import { Database, FileSpreadsheet, ShieldCheck } from "lucide-react";
import { SourceStatusPill } from "@/components/status";
import { Badge, Card, Skeleton } from "@/components/ui";
import { getDataSources, getMembership, getProject, getRequestTime } from "@/lib/data";
import { formatRelative } from "@/lib/format";
import { isAtLeast, type DataSource } from "@/lib/types";
import { NewSourceForms, SourceActions } from "./sources-client";

export const metadata: Metadata = { title: "Fontes de dados" };

/**
 * Fontes de dados (spec 7.2): de onde a DevGuard lê para comparar.
 *   PostgreSQL: conecta no banco do cliente, SOMENTE LEITURA.
 *   CSV: arquivo importado (exportação do ERP, planilha do financeiro...).
 */
export default function SourcesPage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/integrity/sources">) {
  return (
    <Suspense fallback={<Skeleton className="h-64" />}>
      <Sources params={params} />
    </Suspense>
  );
}

async function Sources({ params }: { params: Promise<{ orgId: string; projectId: string }> }) {
  const { orgId, projectId } = await params;
  const [membership, project, sources, now] = await Promise.all([
    getMembership(orgId),
    getProject(orgId, projectId),
    getDataSources(orgId, projectId),
    getRequestTime(),
  ]);
  const canManage = isAtLeast(membership.role, "ADMIN");
  const canPreview = isAtLeast(membership.role, "DEVELOPER");

  return (
    <div className="flex flex-col gap-4">
      {canManage ? (
        <NewSourceForms
          organizationId={orgId}
          projectId={projectId}
          environments={project.environments.map((environment) => ({ id: environment.id, name: environment.name }))}
        />
      ) : null}

      {sources.length === 0 ? (
        <Card className="flex flex-col items-center gap-2 px-6 py-10 text-center">
          <Database className="h-8 w-8 text-faint" />
          <p className="font-medium">Nenhuma fonte de dados</p>
          <p className="max-w-md text-sm text-muted">
            Cadastre as duas pontas que devem &quot;bater&quot;: por exemplo, o banco do checkout e a exportação do ERP.
          </p>
        </Card>
      ) : (
        <ul className="grid gap-3 md:grid-cols-2">
          {sources.map((source) => (
            <li key={source.id}>
              <SourceCard
                source={source}
                now={now}
                actions={
                  <SourceActions
                    organizationId={orgId}
                    projectId={projectId}
                    source={{ id: source.id, name: source.name, type: source.type }}
                    canManage={canManage}
                    canPreview={canPreview}
                  />
                }
              />
            </li>
          ))}
        </ul>
      )}

      <p className="flex items-start gap-2 text-xs text-faint">
        <ShieldCheck className="mt-0.5 h-4 w-4 shrink-0" />
        A senha é cifrada (AES-256-GCM) e nunca volta para a tela. A conexão abre em modo somente leitura: mesmo com um
        usuário que pode escrever, a DevGuard não altera nada. Ainda assim, crie um usuário só de leitura para ela.
      </p>
    </div>
  );
}

function SourceCard({ source, now, actions }: { source: DataSource; now: number; actions: React.ReactNode }) {
  const Icon = source.type === "CSV" ? FileSpreadsheet : Database;
  return (
    <Card className="flex h-full flex-col gap-3 p-4">
      <div className="flex items-start justify-between gap-3">
        <div className="flex min-w-0 items-start gap-2.5">
          <Icon className="mt-0.5 h-5 w-5 shrink-0 text-muted" />
          <div className="min-w-0">
            <p className="truncate font-medium">{source.name}</p>
            <p className="text-xs text-faint">
              {source.type === "CSV" ? "CSV" : "PostgreSQL"} · {source.environment.name}
            </p>
          </div>
        </div>
        <SourceStatusPill status={source.status} />
      </div>

      {source.postgres ? (
        <dl className="grid grid-cols-[auto_1fr] gap-x-3 gap-y-1 text-xs">
          <dt className="text-faint">Servidor</dt>
          <dd className="truncate font-mono">
            {source.postgres.host}:{source.postgres.port}/{source.postgres.database}
          </dd>
          <dt className="text-faint">Usuário</dt>
          <dd className="font-mono">{source.postgres.username}</dd>
          <dt className="text-faint">SSL</dt>
          <dd>{source.postgres.sslMode}</dd>
          <dt className="text-faint">Testada</dt>
          <dd>{formatRelative(source.lastTestedAt, now)}</dd>
        </dl>
      ) : null}
      {source.csv ? (
        <div className="text-xs">
          <p className="text-muted">
            <span className="font-mono">{source.csv.fileName}</span> · {source.csv.rowCount.toLocaleString("pt-BR")} linhas
          </p>
          <p className="mt-1.5 flex flex-wrap gap-1">
            {source.csv.columns.map((column) => (
              <Badge key={column}>{column}</Badge>
            ))}
          </p>
        </div>
      ) : null}
      {source.status === "FAILED" && source.lastTestError ? (
        <p className="rounded-md border border-danger/30 bg-danger/5 px-2.5 py-1.5 text-xs text-danger">{source.lastTestError}</p>
      ) : null}

      <div className="mt-auto">{actions}</div>
    </Card>
  );
}
