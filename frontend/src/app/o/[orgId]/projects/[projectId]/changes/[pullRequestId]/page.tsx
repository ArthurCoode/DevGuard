import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { ArrowLeft, ExternalLink, FileCode2, Info as InfoIcon } from "lucide-react";
import { PullRequestStatePill, RiskPill } from "@/components/status";
import { Card, Skeleton, cn } from "@/components/ui";
import { RISK } from "@/lib/changes";
import { getPullRequest } from "@/lib/data";
import { formatDateTime } from "@/lib/format";

export const metadata: Metadata = { title: "Mudança" };

export default function PullRequestPage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/changes/[pullRequestId]">) {
  return (
    <Suspense fallback={<Skeleton className="h-96" />}>
      <PullRequestView params={params} />
    </Suspense>
  );
}

const FILE_STATUS: Record<string, string> = {
  added: "novo",
  removed: "apagado",
  modified: "alterado",
  renamed: "renomeado",
  copied: "copiado",
  changed: "alterado",
};

async function PullRequestView({ params }: { params: Promise<{ orgId: string; projectId: string; pullRequestId: string }> }) {
  const { orgId, projectId, pullRequestId } = await params;
  const detail = await getPullRequest(orgId, projectId, pullRequestId);
  const pr = detail.pullRequest;

  return (
    <div className="flex flex-col gap-5">
      <div>
        <Link href={`/o/${orgId}/projects/${projectId}/changes`} className="mb-2 inline-flex items-center gap-1 text-sm text-muted hover:text-ink">
          <ArrowLeft className="h-4 w-4" /> Mudanças
        </Link>
        <div className="flex flex-wrap items-center gap-2">
          <span className="font-mono text-lg font-semibold text-muted">#{pr.number}</span>
          <h2 className="text-lg font-semibold">{pr.title}</h2>
        </div>
        <div className="mt-2 flex flex-wrap items-center gap-2 text-sm">
          <RiskPill level={pr.riskLevel} score={pr.riskScore} />
          <PullRequestStatePill state={pr.state} draft={pr.draft} />
          <span className="text-muted">· {RISK[pr.riskLevel].help}</span>
        </div>
      </div>

      <div className="grid gap-5 lg:grid-cols-[1fr_320px]">
        <div className="flex min-w-0 flex-col gap-6">
          <section>
            <h3 className="mb-1 text-sm font-semibold uppercase tracking-wide text-faint">Por que esse risco</h3>
            <p className="mb-3 text-xs text-faint">
              Calculado por regras, sem IA: cada fator soma pontos (máximo 100). Serve para priorizar a revisão, não para bloquear.
            </p>
            {detail.factors.length === 0 ? (
              <Card className="p-4 text-sm text-muted">Nenhum fator de risco: mudança pequena, com testes e fora de áreas sensíveis.</Card>
            ) : (
              <ul className="flex flex-col gap-2">
                {detail.factors.map((factor) => (
                  <li key={factor.code}>
                    <Card className="flex items-start gap-3 p-3">
                      <span
                        className={cn(
                          "mt-0.5 w-10 shrink-0 text-right font-mono text-sm font-semibold tabular-nums",
                          factor.points >= 15 ? "text-danger" : factor.points > 0 ? "text-warning" : "text-faint",
                        )}
                      >
                        {factor.points > 0 ? `+${factor.points}` : <InfoIcon className="ml-auto h-4 w-4" aria-label="informativo" />}
                      </span>
                      <div className="min-w-0">
                        <p className="text-sm font-medium">{factor.title}</p>
                        <p className="mt-0.5 break-words text-sm text-muted">{factor.detail}</p>
                      </div>
                    </Card>
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section>
            <h3 className="mb-3 flex items-center gap-2 text-sm font-semibold uppercase tracking-wide text-faint">
              <FileCode2 className="h-4 w-4" /> Arquivos ({detail.files?.length ?? pr.changedFiles})
            </h3>
            {detail.files === null ? (
              <Card className="p-4 text-sm text-muted">
                A lista de arquivos não foi buscada: a integração não tem token de leitura. Com o token, o risco também considera
                banco de dados, áreas sensíveis, infraestrutura e testes.
              </Card>
            ) : (
              <Card className="overflow-hidden">
                <ul className="divide-y divide-line text-sm">
                  {detail.files.map((file) => (
                    <li key={file.path} className="flex items-center gap-3 px-4 py-2">
                      <span className="min-w-0 flex-1 truncate font-mono text-xs" title={file.path}>
                        {file.path}
                      </span>
                      <span className="w-20 shrink-0 text-xs text-faint">{FILE_STATUS[file.status] ?? file.status}</span>
                      <span className="w-24 shrink-0 text-right font-mono text-xs tabular-nums">
                        <span className="text-success">+{file.additions}</span> <span className="text-danger">−{file.deletions}</span>
                      </span>
                    </li>
                  ))}
                </ul>
              </Card>
            )}
          </section>
        </div>

        <aside className="flex flex-col gap-4">
          <Card className="flex flex-col gap-2 p-4 text-sm">
            <Info label="Repositório" value={pr.repository} />
            <Info label="Autor" value={pr.author ?? "—"} />
            <Info label="Branch" value={pr.headBranch && pr.baseBranch ? `${pr.headBranch} → ${pr.baseBranch}` : "—"} />
            <Info label="Tamanho" value={`+${pr.additions} −${pr.deletions} em ${pr.changedFiles} arquivo(s)`} />
            <Info label="Aberto em" value={formatDateTime(pr.openedAt)} />
            <Info label="Integrado em" value={pr.mergedAt ? formatDateTime(pr.mergedAt) : "—"} />
            <Info label="Analisado em" value={formatDateTime(detail.analyzedAt)} />
            {detail.headSha ? <Info label="Commit" value={detail.headSha.slice(0, 7)} /> : null}
          </Card>
          {pr.url ? (
            <a
              href={pr.url}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center justify-center gap-1.5 rounded-md border border-line px-3 py-2 text-sm text-ink hover:border-line-strong"
            >
              Abrir no GitHub <ExternalLink className="h-3.5 w-3.5" />
            </a>
          ) : null}
        </aside>
      </div>
    </div>
  );
}

function Info({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex justify-between gap-3">
      <span className="text-faint">{label}</span>
      <span className="truncate text-right">{value}</span>
    </div>
  );
}
