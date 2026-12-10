import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { ChevronRight, GitPullRequest } from "lucide-react";
import { PullRequestStatePill, RiskPill } from "@/components/status";
import { Card, Skeleton, cn } from "@/components/ui";
import { getGitHubIntegration, getMembership, getPullRequests, getRequestTime, type PullRequestFilters } from "@/lib/data";
import { formatRelative } from "@/lib/format";
import { isAtLeast } from "@/lib/types";

export const metadata: Metadata = { title: "Mudanças" };

export default function ChangesPage({ params, searchParams }: PageProps<"/o/[orgId]/projects/[projectId]/changes">) {
  return (
    <Suspense fallback={<Skeleton className="h-80" />}>
      <ChangeList params={params} searchParams={searchParams} />
    </Suspense>
  );
}

type Params = Promise<{ orgId: string; projectId: string }>;
type SearchParams = Record<string, string | string[] | undefined>;

const VIEWS = {
  all: { label: "Todos", filters: {} },
  open: { label: "Abertos", filters: { state: "OPEN" } },
  merged: { label: "Integrados", filters: { state: "MERGED" } },
  risky: { label: "Risco alto e crítico", filters: { risk: "HIGH,CRITICAL" } },
} satisfies Record<string, { label: string; filters: PullRequestFilters }>;

type View = keyof typeof VIEWS;

function single(value: string | string[] | undefined): string | undefined {
  const result = Array.isArray(value) ? value[0] : value;
  return result?.trim() || undefined;
}

async function ChangeList({ params, searchParams }: { params: Params; searchParams: Promise<SearchParams> }) {
  const [{ orgId, projectId }, query] = await Promise.all([params, searchParams]);
  const view: View = (single(query.view) as View) in VIEWS ? (single(query.view) as View) : "all";
  const cursor = single(query.cursor);
  const [page, now, membership] = await Promise.all([
    getPullRequests(orgId, projectId, { ...VIEWS[view].filters, cursor }),
    getRequestTime(),
    getMembership(orgId),
  ]);

  const base = `/o/${orgId}/projects/${projectId}/changes`;
  const hrefWith = (extra: Record<string, string | undefined>) => {
    const next = new URLSearchParams();
    for (const [key, value] of Object.entries({ view: view === "all" ? undefined : view, ...extra })) {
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
            href={hrefWith({ view: key === "all" ? undefined : key })}
            aria-current={view === key ? "true" : undefined}
            className={cn("rounded-md px-2.5 py-1 text-sm transition-colors", view === key ? "bg-surface-2 text-ink" : "text-muted hover:text-ink")}
          >
            {VIEWS[key].label}
          </Link>
        ))}
      </nav>

      {page.items.length === 0 ? (
        view === "all" && !cursor ? (
          <EmptyState orgId={orgId} projectId={projectId} canConfigure={isAtLeast(membership.role, "DEVELOPER")} />
        ) : (
          <Card className="p-6 text-center text-sm text-muted">Nada nesta visão.</Card>
        )
      ) : (
        <ul className="flex flex-col gap-2">
          {page.items.map((pr) => (
            <li key={pr.id}>
              <Link href={`${base}/${pr.id}`} className="group block">
                <Card className="flex flex-wrap items-center gap-4 p-4 transition-colors group-hover:border-line-strong">
                  <span className="w-14 shrink-0 font-mono text-sm font-semibold text-muted">#{pr.number}</span>
                  <div className="min-w-0 flex-1">
                    <p className="truncate font-medium group-hover:text-link">{pr.title}</p>
                    <p className="mt-0.5 text-xs text-faint">
                      {pr.author ?? "autor desconhecido"} ·{" "}
                      {pr.mergedAt ? `integrado ${formatRelative(pr.mergedAt, now)}` : `aberto ${formatRelative(pr.openedAt, now)}`} ·{" "}
                      <span className="text-success">+{pr.additions}</span> <span className="text-danger">−{pr.deletions}</span> em{" "}
                      {pr.changedFiles} arquivo(s)
                    </p>
                  </div>
                  <RiskPill level={pr.riskLevel} score={pr.riskScore} />
                  <PullRequestStatePill state={pr.state} draft={pr.draft} />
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

async function EmptyState({ orgId, projectId, canConfigure }: { orgId: string; projectId: string; canConfigure: boolean }) {
  // VIEWER não pode ler a integração (403): para ele, a mensagem genérica basta.
  const integration = canConfigure ? await getGitHubIntegration(orgId, projectId) : null;
  return (
    <Card className="flex flex-col items-center gap-2 px-6 py-10 text-center">
      <GitPullRequest className="h-8 w-8 text-faint" />
      {integration && !integration.configured ? (
        <>
          <p className="text-base font-semibold text-ink-strong">Conecte o GitHub para ver as mudanças aqui</p>
          <p className="max-w-md text-[15px] text-muted">
            Cada Pull Request aberto ou integrado ganha um risco de 0 a 100, explicado ponto a ponto. Se um problema começar
            logo depois de um PR, ele aparece no diagnóstico.
          </p>
          <Link href={`/o/${orgId}/projects/${projectId}/settings#github`} className="mt-2 text-sm font-medium text-link hover:underline">
            Configurar a integração →
          </Link>
        </>
      ) : (
        <>
          <p className="text-base font-semibold text-ink-strong">Nenhum Pull Request recebido ainda</p>
          <p className="max-w-md text-[15px] text-muted">
            {integration?.configured
              ? `Integração com ${integration.repository} ativa. O próximo PR aberto ou atualizado aparece aqui.`
              : "Quando o GitHub estiver conectado, os PRs do repositório aparecem aqui."}
          </p>
        </>
      )}
    </Card>
  );
}
