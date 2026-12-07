import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { ChevronRight, ShieldCheck, UserX } from "lucide-react";
import { IncidentStatusPill, SeverityPill } from "@/components/status";
import { Card, Skeleton, cn } from "@/components/ui";
import { getIncidentSummary, getIncidents, getRequestTime, type IncidentFilters } from "@/lib/data";
import { formatRelative } from "@/lib/format";
import { formatMinutes } from "@/lib/incidents";

export const metadata: Metadata = { title: "Problemas" };

/**
 * Lista de incidentes (Fase 3). A pergunta da tela é "o que está pegando
 * fogo agora?", então a visão padrão é ATIVOS (tudo menos resolvido).
 */
export default function IncidentsPage({ params, searchParams }: PageProps<"/o/[orgId]/projects/[projectId]/incidents">) {
  return (
    <div className="flex flex-col gap-5">
      <Suspense fallback={<Skeleton className="h-20" />}>
        <SummaryCards params={params} />
      </Suspense>
      <Suspense fallback={<Skeleton className="h-80" />}>
        <IncidentList params={params} searchParams={searchParams} />
      </Suspense>
    </div>
  );
}

type Params = Promise<{ orgId: string; projectId: string }>;
type SearchParams = Record<string, string | string[] | undefined>;

const ACTIVE = "OPEN,INVESTIGATING,MITIGATED";

const VIEWS = {
  active: { label: "Ativos", filters: { status: ACTIVE } },
  mine: { label: "Comigo", filters: { status: ACTIVE, assignee: "me" } },
  unassigned: { label: "Sem responsável", filters: { status: ACTIVE, assignee: "none" } },
  urgent: { label: "Críticos e altos", filters: { status: ACTIVE, severity: "CRITICAL,HIGH" } },
  resolved: { label: "Resolvidos", filters: { status: "RESOLVED" } },
  all: { label: "Todos", filters: {} },
} satisfies Record<string, { label: string; filters: IncidentFilters }>;

type View = keyof typeof VIEWS;

function single(value: string | string[] | undefined): string | undefined {
  const result = Array.isArray(value) ? value[0] : value;
  return result?.trim() || undefined;
}

/**
 * MTTA e MTTR ao lado das contagens: não basta saber quantos problemas
 * existem, importa quão rápido a equipe reage e resolve.
 */
async function SummaryCards({ params }: { params: Params }) {
  const { orgId, projectId } = await params;
  const summary = await getIncidentSummary(orgId, projectId);
  const urgent = summary.activeBySeverity.CRITICAL + summary.activeBySeverity.HIGH;
  const cards = [
    { label: "Ativos", value: String(summary.active), tone: summary.active > 0 ? "text-ink" : "text-success" },
    { label: "Críticos e altos", value: String(urgent), tone: urgent > 0 ? "text-danger" : "text-muted" },
    { label: "Sem responsável", value: String(summary.activeUnassigned), tone: summary.activeUnassigned > 0 ? "text-warning" : "text-muted" },
    { label: "Tempo até assumir (MTTA)", value: formatMinutes(summary.meanMinutesToAcknowledge), tone: "text-ink", hint: "média, 30 dias" },
    { label: "Tempo até resolver (MTTR)", value: formatMinutes(summary.meanMinutesToResolve), tone: "text-ink", hint: `${summary.resolvedLast30Days} resolvido(s) em 30 dias` },
  ];
  return (
    <div className="grid grid-cols-2 gap-3 md:grid-cols-5">
      {cards.map((card) => (
        <Card key={card.label} className="p-4">
          <p className="text-xs text-faint">{card.label}</p>
          <p className={cn("mt-1 text-2xl font-semibold tabular-nums", card.tone)}>{card.value}</p>
          {card.hint ? <p className="mt-0.5 text-[11px] text-faint">{card.hint}</p> : null}
        </Card>
      ))}
    </div>
  );
}

async function IncidentList({ params, searchParams }: { params: Params; searchParams: Promise<SearchParams> }) {
  const [{ orgId, projectId }, query] = await Promise.all([params, searchParams]);
  const view: View = (single(query.view) as View) in VIEWS ? (single(query.view) as View) : "active";
  const cursor = single(query.cursor);
  const [page, now] = await Promise.all([getIncidents(orgId, projectId, { ...VIEWS[view].filters, cursor }), getRequestTime()]);

  const base = `/o/${orgId}/projects/${projectId}/incidents`;
  const hrefWith = (extra: Record<string, string | undefined>) => {
    const next = new URLSearchParams();
    for (const [key, value] of Object.entries({ view: view === "active" ? undefined : view, ...extra })) {
      if (value) next.set(key, value);
    }
    const qs = next.toString();
    return qs ? `${base}?${qs}` : base;
  };

  return (
    <div className="flex flex-col gap-4">
      <nav className="flex flex-wrap gap-1" aria-label="Visões">
        {(Object.keys(VIEWS) as View[]).map((key) => (
          <Link
            key={key}
            href={hrefWith({ view: key === "active" ? undefined : key })}
            aria-current={view === key ? "true" : undefined}
            className={cn("rounded-md px-2.5 py-1 text-sm transition-colors", view === key ? "bg-surface-2 text-ink" : "text-muted hover:text-ink")}
          >
            {VIEWS[key].label}
          </Link>
        ))}
      </nav>

      {page.items.length === 0 ? (
        <Card className="flex flex-col items-center gap-2 px-6 py-10 text-center text-sm text-muted">
          <ShieldCheck className="h-8 w-8 text-success" />
          {view === "active" ? (
            <>
              <p className="text-base font-semibold text-ink-strong">Nenhum problema agora. Tudo certo!</p>
              <p className="max-w-md text-[15px]">
                Você não precisa criar problemas: eles abrem sozinhos quando um alerta grave dispara ou quando a conferência
                encontra dados que não batem. Avisos da mesma hora são juntados num problema só.
              </p>
            </>
          ) : (
            <p>Nada nesta visão.</p>
          )}
        </Card>
      ) : (
        <ul className="flex flex-col gap-2">
          {page.items.map((incident) => (
            <li key={incident.id}>
              <Link href={`${base}/${incident.id}`} className="group block">
                <Card className="flex flex-wrap items-center gap-4 p-4 transition-colors group-hover:border-line-strong">
                  <span className="w-16 shrink-0 font-mono text-sm font-semibold text-muted">{incident.key}</span>
                  <div className="min-w-0 flex-1">
                    <p className="truncate font-medium group-hover:text-link">{incident.title}</p>
                    <p className="mt-0.5 text-xs text-faint">
                      aberto {formatRelative(incident.openedAt, now)} · {incident.signalCount}{" "}
                      {incident.signalCount === 1 ? "sinal" : "sinais"}
                      {incident.status !== "RESOLVED" ? (
                        incident.activeSignals > 0 ? (
                          <span className="text-danger"> · {incident.activeSignals} ainda ativo(s)</span>
                        ) : (
                          <span className="text-success"> · sintomas pararam</span>
                        )
                      ) : null}
                    </p>
                  </div>
                  <SeverityPill severity={incident.severity} />
                  <IncidentStatusPill status={incident.status} />
                  <span className="w-32 truncate text-right text-sm text-muted">
                    {incident.assignee ? (
                      incident.assignee.name
                    ) : (
                      <span className="inline-flex items-center gap-1 text-faint">
                        <UserX className="h-3.5 w-3.5" /> ninguém
                      </span>
                    )}
                  </span>
                  <ChevronRight className="h-4 w-4 text-faint" />
                </Card>
              </Link>
            </li>
          ))}
        </ul>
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
