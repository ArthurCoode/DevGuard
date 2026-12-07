import type { Metadata } from "next";
import Form from "next/form";
import Link from "next/link";
import { Suspense } from "react";
import { CheckCircle2, ChevronRight, Search, UserX } from "lucide-react";
import { DivergenceStatusPill, SeverityPill } from "@/components/status";
import { Button, Card, Skeleton, cn } from "@/components/ui";
import {
  getDivergenceSummary,
  getDivergences,
  getIntegrityRules,
  getRequestTime,
  type DivergenceFilters,
} from "@/lib/data";
import { formatRelative } from "@/lib/format";
import { DIVERGENCE_TYPE } from "@/lib/integrity";

export const metadata: Metadata = { title: "Dados que não batem" };

/**
 * Central de divergências (spec 7.6 e 7.7). A pergunta da tela é
 * "o que precisa da minha atenção?", então a visão padrão é ABERTAS.
 * Filtros na URL, como na lista de operações: o link pode ser compartilhado.
 */
export default function DivergencesPage({ params, searchParams }: PageProps<"/o/[orgId]/projects/[projectId]/integrity">) {
  return (
    <div className="flex flex-col gap-5">
      <Suspense fallback={<Skeleton className="h-20" />}>
        <SummaryCards params={params} />
      </Suspense>
      <Suspense fallback={<Skeleton className="h-80" />}>
        <DivergenceList params={params} searchParams={searchParams} />
      </Suspense>
    </div>
  );
}

type Params = Promise<{ orgId: string; projectId: string }>;
type SearchParams = Record<string, string | string[] | undefined>;

const OPEN = "NEW,INVESTIGATING,ACKNOWLEDGED";

/** Cada visão = um conjunto de filtros da API. */
const VIEWS = {
  open: { label: "Abertas", filters: { status: OPEN } },
  mine: { label: "Comigo", filters: { status: OPEN, assignee: "me" } },
  unassigned: { label: "Sem responsável", filters: { status: OPEN, assignee: "none" } },
  urgent: { label: "Críticas e altas", filters: { status: OPEN, severity: "CRITICAL,HIGH" } },
  resolved: { label: "Resolvidas", filters: { status: "RESOLVED" } },
  ignored: { label: "Ignoradas", filters: { status: "IGNORED" } },
  all: { label: "Todas", filters: {} },
} satisfies Record<string, { label: string; filters: DivergenceFilters }>;

type View = keyof typeof VIEWS;

function single(value: string | string[] | undefined): string | undefined {
  const result = Array.isArray(value) ? value[0] : value;
  return result?.trim() || undefined;
}

async function SummaryCards({ params }: { params: Params }) {
  const { orgId, projectId } = await params;
  const summary = await getDivergenceSummary(orgId, projectId);
  const urgent = summary.openBySeverity.CRITICAL + summary.openBySeverity.HIGH;
  const cards = [
    { label: "Abertas", value: summary.open, tone: summary.open > 0 ? "text-ink" : "text-success" },
    { label: "Críticas e altas", value: urgent, tone: urgent > 0 ? "text-danger" : "text-muted" },
    { label: "Sem responsável", value: summary.openUnassigned, tone: summary.openUnassigned > 0 ? "text-warning" : "text-muted" },
    { label: "Resolvidas", value: summary.byStatus.RESOLVED, tone: "text-muted" },
  ];
  return (
    <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
      {cards.map((card) => (
        <Card key={card.label} className="p-4">
          <p className="text-xs text-faint">{card.label}</p>
          <p className={cn("mt-1 text-2xl font-semibold tabular-nums", card.tone)}>{card.value}</p>
        </Card>
      ))}
    </div>
  );
}

async function DivergenceList({ params, searchParams }: { params: Params; searchParams: Promise<SearchParams> }) {
  const [{ orgId, projectId }, query] = await Promise.all([params, searchParams]);
  const view: View = (single(query.view) as View) in VIEWS ? (single(query.view) as View) : "open";
  const ruleId = single(query.ruleId);
  const recordKey = single(query.recordKey);
  const cursor = single(query.cursor);

  const [page, rules, now] = await Promise.all([
    getDivergences(orgId, projectId, { ...VIEWS[view].filters, ruleId, recordKey, cursor }),
    getIntegrityRules(orgId, projectId),
    getRequestTime(),
  ]);

  const base = `/o/${orgId}/projects/${projectId}/integrity`;
  function hrefWith(extra: Record<string, string | undefined>) {
    const next = new URLSearchParams();
    for (const [key, value] of Object.entries({ view: view === "open" ? undefined : view, ruleId, recordKey, ...extra })) {
      if (value) next.set(key, value);
    }
    const qs = next.toString();
    return qs ? `${base}?${qs}` : base;
  }

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <nav className="flex flex-wrap gap-1" aria-label="Visões">
          {(Object.keys(VIEWS) as View[]).map((key) => (
            <Link
              key={key}
              href={hrefWith({ view: key === "open" ? undefined : key })}
              aria-current={view === key ? "true" : undefined}
              className={cn(
                "rounded-md px-2.5 py-1 text-sm transition-colors",
                view === key ? "bg-surface-2 text-ink" : "text-muted hover:text-ink",
              )}
            >
              {VIEWS[key].label}
            </Link>
          ))}
        </nav>

        <Form action={base} className="flex flex-wrap items-center gap-2">
          {view !== "open" ? <input type="hidden" name="view" value={view} /> : null}
          <select
            name="ruleId"
            defaultValue={ruleId ?? ""}
            aria-label="Regra"
            className="h-9 max-w-56 rounded-md border border-line-strong bg-canvas px-2 text-sm text-ink outline-none focus:border-accent"
          >
            <option value="">Todas as regras</option>
            {rules.map((rule) => (
              <option key={rule.id} value={rule.id}>
                {rule.name}
              </option>
            ))}
          </select>
          <div className="relative">
            <Search className="pointer-events-none absolute left-2.5 top-2.5 h-4 w-4 text-faint" />
            <input
              name="recordKey"
              defaultValue={recordKey ?? ""}
              placeholder="identificador exato"
              aria-label="Buscar por identificador do registro"
              className="h-9 w-48 rounded-md border border-line-strong bg-canvas pl-8 pr-2 font-mono text-sm text-ink outline-none placeholder:font-sans placeholder:text-faint focus:border-accent"
            />
          </div>
          <Button type="submit" variant="secondary">
            Filtrar
          </Button>
        </Form>
      </div>

      {page.items.length === 0 ? (
        <Card className="flex flex-col items-center gap-2 px-6 py-10 text-center text-sm text-muted">
          <CheckCircle2 className="h-8 w-8 text-success" />
          {view === "open" && !ruleId && !recordKey ? (
            <>
              <p className="text-base font-semibold text-ink-strong">Nenhum dado fora do lugar</p>
              <p className="max-w-md text-[15px]">
                Tudo o que foi conferido bate. Ainda não configurou nada? Comece em{" "}
                <Link href={`${base}/sources`} className="font-medium text-link hover:underline">
                  Conexões
                </Link>{" "}
                e depois crie uma{" "}
                <Link href={`${base}/rules/new`} className="font-medium text-link hover:underline">
                  regra de conferência
                </Link>
                .
              </p>
            </>
          ) : (
            <p>Nada com esses filtros.</p>
          )}
        </Card>
      ) : (
        <Card className="overflow-x-auto">
          <table className="w-full min-w-[900px] text-sm">
            <thead className="border-b border-line text-left text-xs text-faint">
              <tr>
                <th className="px-4 py-2 font-medium">Registro</th>
                <th className="px-4 py-2 font-medium">Problema</th>
                <th className="px-4 py-2 font-medium">Gravidade</th>
                <th className="px-4 py-2 font-medium">Status</th>
                <th className="px-4 py-2 font-medium">Responsável</th>
                <th className="px-4 py-2 text-right font-medium">Visto</th>
                <th className="w-8" />
              </tr>
            </thead>
            <tbody>
              {page.items.map((d) => (
                <tr key={d.id} className="border-b border-line align-top last:border-0 hover:bg-surface-2/50">
                  <td className="px-4 py-2.5">
                    <Link href={`${base}/divergences/${d.id}`} className="font-mono text-[13px] font-medium hover:text-link">
                      {d.recordKey}
                    </Link>
                    <p className="text-xs text-faint">{d.ruleName}</p>
                  </td>
                  <td className="max-w-80 px-4 py-2.5">
                    <p className="font-medium">{DIVERGENCE_TYPE[d.type].label}</p>
                    <p className="text-xs text-muted">{d.message}</p>
                  </td>
                  <td className="px-4 py-2.5">
                    <SeverityPill severity={d.severity} />
                  </td>
                  <td className="px-4 py-2.5">
                    <DivergenceStatusPill status={d.status} />
                    {!d.stillPresent ? <p className="mt-1 text-xs text-success">não encontrada na última execução</p> : null}
                  </td>
                  <td className="px-4 py-2.5 text-muted">
                    {d.assignee ? (
                      d.assignee.name
                    ) : (
                      <span className="inline-flex items-center gap-1 text-faint">
                        <UserX className="h-3.5 w-3.5" /> ninguém
                      </span>
                    )}
                  </td>
                  <td className="px-4 py-2.5 text-right text-muted">
                    {formatRelative(d.lastSeenAt, now)}
                    {d.occurrenceCount > 1 ? <p className="text-xs text-faint">{d.occurrenceCount}× seguidas</p> : null}
                  </td>
                  <td className="pr-3 pt-2.5">
                    <Link href={`${base}/divergences/${d.id}`} aria-label={`Abrir ${d.recordKey}`} className="text-faint hover:text-ink">
                      <ChevronRight className="h-4 w-4" />
                    </Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}

      <div className="flex justify-end gap-3">
        {cursor ? (
          <Link href={hrefWith({})} className="text-sm text-muted hover:text-ink">
            Voltar ao início
          </Link>
        ) : null}
        {page.nextCursor ? (
          <Link href={hrefWith({ cursor: page.nextCursor })} className="text-sm font-medium text-link hover:underline">
            Próxima página →
          </Link>
        ) : null}
      </div>
    </div>
  );
}
