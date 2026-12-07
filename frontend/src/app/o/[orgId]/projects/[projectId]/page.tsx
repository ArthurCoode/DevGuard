import type { Metadata } from "next";
import Form from "next/form";
import Link from "next/link";
import { Suspense } from "react";
import { Activity, ChevronRight, Search } from "lucide-react";
import { OperationStatusPill, SequenceStatusPill } from "@/components/status";
import { Button, buttonClasses, Card, EmptyState, Skeleton, cn } from "@/components/ui";
import { getOperations, getProject, getRequestTime, type OperationFilters } from "@/lib/data";
import { formatDuration, formatRelative } from "@/lib/format";

export const metadata: Metadata = { title: "Operações" };

/**
 * Lista de operações do projeto (spec 6.3/6.4).
 *
 * Os filtros moram na URL (?status=failed&environment=production). Vantagens:
 * o link pode ser compartilhado ("olha essas vendas paradas"), o botão
 * voltar do navegador funciona, e recarregar a página mantém o filtro.
 */
export default function OperationsPage({ params, searchParams }: PageProps<"/o/[orgId]/projects/[projectId]">) {
  return (
    <Suspense fallback={<OperationsSkeleton />}>
      <Operations params={params} searchParams={searchParams} />
    </Suspense>
  );
}

/** Atalhos de filtro: cada um vira um link com os parâmetros certos. */
const QUICK_FILTERS = [
  { key: "all", label: "Todas", query: {} },
  { key: "failed", label: "Com falha", query: { status: "failed" } },
  { key: "stalled", label: "Paradas", query: { sequenceStatus: "STALLED" } },
  { key: "late", label: "Atrasadas", query: { sequenceStatus: "COMPLETED_LATE" } },
  { key: "running", label: "Em andamento", query: { sequenceStatus: "IN_PROGRESS" } },
] as const;

type SearchParams = Record<string, string | string[] | undefined>;

function single(value: string | string[] | undefined): string | undefined {
  const result = Array.isArray(value) ? value[0] : value;
  return result?.trim() || undefined;
}

async function Operations({
  params,
  searchParams,
}: {
  params: Promise<{ orgId: string; projectId: string }>;
  searchParams: Promise<SearchParams>;
}) {
  const [{ orgId, projectId }, query] = await Promise.all([params, searchParams]);
  const filters: OperationFilters = {
    status: single(query.status),
    sequenceStatus: single(query.sequenceStatus),
    environment: single(query.environment),
    correlationId: single(query.correlationId),
    cursor: single(query.cursor),
  };

  const [project, page] = await Promise.all([
    getProject(orgId, projectId),
    getOperations(orgId, projectId, filters),
  ]);

  const base = `/o/${orgId}/projects/${projectId}`;
  const activeQuick =
    QUICK_FILTERS.find(
      (filter) =>
        (filter.query as Record<string, string>).status === filters.status &&
        (filter.query as Record<string, string>).sequenceStatus === filters.sequenceStatus,
    )?.key ?? "custom";
  const hasFilters = Boolean(filters.status || filters.sequenceStatus || filters.environment || filters.correlationId);
  const now = await getRequestTime();

  /** Monta a URL mantendo os filtros "laterais" (ambiente, busca) ao trocar o atalho. */
  function hrefWith(extra: Record<string, string | undefined>) {
    const next = new URLSearchParams();
    const merged = { environment: filters.environment, correlationId: filters.correlationId, ...extra };
    for (const [key, value] of Object.entries(merged)) {
      if (value) next.set(key, value);
    }
    const qs = next.toString();
    return qs ? `${base}?${qs}` : base;
  }

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <nav className="flex flex-wrap gap-1" aria-label="Filtros rápidos">
          {QUICK_FILTERS.map((filter) => (
            <Link
              key={filter.key}
              href={hrefWith(filter.query)}
              aria-current={activeQuick === filter.key ? "true" : undefined}
              className={cn(
                "rounded-md px-2.5 py-1 text-sm transition-colors",
                activeQuick === filter.key ? "bg-surface-2 text-ink" : "text-muted hover:text-ink",
              )}
            >
              {filter.label}
            </Link>
          ))}
        </nav>

        {/*
          <Form> do Next: um <form method="get"> que navega sem recarregar a
          página. Os campos viram ?environment=...&correlationId=... na URL.
          Os hidden preservam o atalho escolhido.
        */}
        <Form action={base} className="flex flex-wrap items-center gap-2">
          {filters.status ? <input type="hidden" name="status" value={filters.status} /> : null}
          {filters.sequenceStatus ? <input type="hidden" name="sequenceStatus" value={filters.sequenceStatus} /> : null}
          <select
            name="environment"
            defaultValue={filters.environment ?? ""}
            aria-label="Ambiente"
            className="h-9 rounded-md border border-line-strong bg-canvas px-2 text-sm text-ink outline-none focus:border-accent"
          >
            <option value="">Todos os ambientes</option>
            {project.environments.map((environment) => (
              <option key={environment.id} value={environment.slug}>
                {environment.name}
              </option>
            ))}
          </select>
          <div className="relative">
            <Search className="pointer-events-none absolute left-2.5 top-2.5 h-4 w-4 text-faint" />
            <input
              name="correlationId"
              defaultValue={filters.correlationId ?? ""}
              placeholder="Buscar pelo código (ex.: venda-1000)"
              aria-label="Buscar por correlationId"
              className="h-9 w-56 rounded-md border border-line-strong bg-canvas pl-8 pr-2 font-mono text-sm text-ink outline-none placeholder:font-sans placeholder:text-faint focus:border-accent"
            />
          </div>
          <Button type="submit" variant="secondary">
            Filtrar
          </Button>
        </Form>
      </div>

      {page.items.length === 0 ? (
        <OperationsEmpty hasFilters={hasFilters} settingsHref={`${base}/settings`} clearHref={base} />
      ) : (
        <Card className="overflow-x-auto">
          <table className="w-full min-w-[820px] text-sm">
            <thead className="border-b border-line text-left text-xs text-faint">
              <tr>
                <th className="px-4 py-2 font-medium">Operação</th>
                <th className="px-4 py-2 font-medium">Onde está</th>
                <th className="px-4 py-2 font-medium">Fluxo esperado</th>
                <th className="px-4 py-2 font-medium">Falhas</th>
                <th className="px-4 py-2 text-right font-medium">Eventos</th>
                <th className="px-4 py-2 text-right font-medium">Duração</th>
                <th className="px-4 py-2 text-right font-medium">Último evento</th>
                <th className="w-8" />
              </tr>
            </thead>
            <tbody>
              {page.items.map((operation) => (
                <tr key={operation.id} className="border-b border-line last:border-0 hover:bg-surface-2/50">
                  <td className="px-4 py-2.5">
                    <Link
                      href={`${base}/operations/${operation.id}`}
                      className="font-mono text-[13px] font-medium hover:text-link"
                    >
                      {operation.correlationId}
                    </Link>
                    <p className="text-xs text-faint">{operation.environment}</p>
                  </td>
                  <td className="px-4 py-2.5">
                    <span className="font-mono text-xs">{operation.lastEventName}</span>
                    <p className="text-xs text-faint">{operation.lastEventSource}</p>
                  </td>
                  <td className="px-4 py-2.5">
                    <SequenceStatusPill status={operation.sequenceStatus} />
                    {operation.missingStep ? (
                      <p className="mt-0.5 text-xs text-danger">
                        faltou <span className="font-mono">{operation.missingStep}</span>
                      </p>
                    ) : null}
                  </td>
                  <td className="px-4 py-2.5">
                    <OperationStatusPill status={operation.status} failureCount={operation.failureCount} />
                  </td>
                  <td className="px-4 py-2.5 text-right tabular-nums text-muted">{operation.eventCount}</td>
                  <td className="px-4 py-2.5 text-right tabular-nums text-muted">{formatDuration(operation.durationMs)}</td>
                  <td className="px-4 py-2.5 text-right text-muted">{formatRelative(operation.lastEventAt, now)}</td>
                  <td className="pr-3">
                    <Link href={`${base}/operations/${operation.id}`} aria-label={`Abrir ${operation.correlationId}`} className="text-faint hover:text-ink">
                      <ChevronRight className="h-4 w-4" />
                    </Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}

      {/*
        Paginação por cursor: a API devolve "nextCursor" (onde a página parou).
        Diferente de ?page=3, não pula nem repete itens quando chegam operações
        novas enquanto você navega — e continua rápida com milhões de linhas.
      */}
      <div className="flex justify-end gap-2">
        {filters.cursor ? (
          <Link href={hrefWith({ status: filters.status, sequenceStatus: filters.sequenceStatus })} className="text-sm text-muted hover:text-ink">
            Voltar ao início
          </Link>
        ) : null}
        {page.nextCursor ? (
          <Link
            href={hrefWith({ status: filters.status, sequenceStatus: filters.sequenceStatus, cursor: page.nextCursor })}
            className="text-sm font-medium text-link hover:underline"
          >
            Próxima página →
          </Link>
        ) : null}
      </div>
    </div>
  );
}

function OperationsEmpty({ hasFilters, settingsHref, clearHref }: { hasFilters: boolean; settingsHref: string; clearHref: string }) {
  if (hasFilters) {
    return (
      <Card className="px-6 py-10 text-center text-sm text-muted">
        Nenhuma operação com esses filtros.{" "}
        <Link href={clearHref} className="font-medium text-link hover:underline">
          Limpar filtros
        </Link>
      </Card>
    );
  }
  return (
    <EmptyState
      icon={<Activity />}
      title="Nenhuma operação ainda"
      action={
        <Link href={settingsHref} className={buttonClasses("primary")}>
          Criar chave de integração
        </Link>
      }
    >
      <p>
        As operações aparecem quando o seu sistema começa a enviar informações para a DevGuard. Por exemplo: o pedido, o
        pagamento e a nota fiscal de uma venda viram uma operação só.
      </p>
      <p className="mt-2 text-sm text-faint">
        Para quem programa: eventos com o mesmo <code className="font-mono">correlationId</code> formam uma operação.
      </p>
    </EmptyState>
  );
}

function OperationsSkeleton() {
  return (
    <div className="flex flex-col gap-4">
      <Skeleton className="h-9" />
      <Skeleton className="h-80" />
    </div>
  );
}
