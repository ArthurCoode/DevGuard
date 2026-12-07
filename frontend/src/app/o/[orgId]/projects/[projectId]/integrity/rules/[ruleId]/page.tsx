import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { ArrowLeft, History } from "lucide-react";
import { RunStatusPill } from "@/components/status";
import { Badge, Card, Skeleton } from "@/components/ui";
import { getDataSources, getIntegrityRule, getIntegrityRuns, getMembership } from "@/lib/data";
import { formatDateTime, formatDuration } from "@/lib/format";
import { COMPARISON_TYPE, frequencyLabel } from "@/lib/integrity";
import { isAtLeast, type IntegrityRule } from "@/lib/types";
import { RuleForm } from "../rule-form";
import { DeleteRuleButton, RunNowButton } from "../rule-buttons";

export const metadata: Metadata = { title: "Regra de conferência" };

/**
 * Uma regra: o histórico de execuções (spec 7.5) primeiro — é o que se vem
 * ver no dia a dia —, depois a configuração (editável para ADMIN).
 */
export default function RulePage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/integrity/rules/[ruleId]">) {
  return (
    <Suspense fallback={<Skeleton className="h-96" />}>
      <Rule params={params} />
    </Suspense>
  );
}

async function Rule({ params }: { params: Promise<{ orgId: string; projectId: string; ruleId: string }> }) {
  const { orgId, projectId, ruleId } = await params;
  const [membership, rule] = await Promise.all([getMembership(orgId), getIntegrityRule(orgId, projectId, ruleId)]);
  const canManage = isAtLeast(membership.role, "ADMIN");
  const base = `/o/${orgId}/projects/${projectId}/integrity`;

  return (
    <div className="flex flex-col gap-6">
      <div>
        <Link href={`${base}/rules`} className="mb-2 inline-flex items-center gap-1 text-sm text-muted hover:text-ink">
          <ArrowLeft className="h-4 w-4" /> Regras
        </Link>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="flex items-center gap-2 text-lg font-semibold">
              {rule.name} {rule.enabled ? null : <Badge>Pausada</Badge>}
            </h2>
            <p className="mt-0.5 text-sm text-muted">
              {rule.description ?? `${rule.left.source.name} × ${rule.right.source.name}`} · {frequencyLabel(rule.frequencyMinutes).toLowerCase()}
              {rule.enabled && rule.nextRunAt ? ` · próxima ${formatDateTime(rule.nextRunAt)}` : ""}
            </p>
          </div>
          <div className="flex items-center gap-3">
            <Link href={`${base}?ruleId=${rule.id}`} className="text-sm font-medium text-link hover:underline">
              Ver dados que não batem →
            </Link>
            {canManage ? <RunNowButton organizationId={orgId} projectId={projectId} ruleId={rule.id} /> : null}
          </div>
        </div>
      </div>

      <section>
        <h3 className="mb-3 flex items-center gap-2 text-sm font-semibold uppercase tracking-wide text-faint">
          <History className="h-4 w-4" /> Execuções
        </h3>
        <Suspense fallback={<Skeleton className="h-40" />}>
          <Runs orgId={orgId} projectId={projectId} ruleId={rule.id} />
        </Suspense>
      </section>

      <section>
        <h3 className="mb-3 text-sm font-semibold uppercase tracking-wide text-faint">Configuração</h3>
        {canManage ? (
          <Suspense fallback={<Skeleton className="h-96" />}>
            <EditForm orgId={orgId} projectId={projectId} rule={rule} />
          </Suspense>
        ) : (
          <ReadOnlySpec rule={rule} />
        )}
      </section>

      {canManage ? (
        <section className="border-t border-line pt-6">
          <DeleteRuleButton organizationId={orgId} projectId={projectId} ruleId={rule.id} />
        </section>
      ) : null}
    </div>
  );
}

async function Runs({ orgId, projectId, ruleId }: { orgId: string; projectId: string; ruleId: string }) {
  const runs = await getIntegrityRuns(orgId, projectId, ruleId, 20);
  if (runs.length === 0) {
    return <Card className="p-4 text-sm text-muted">Esta regra ainda não rodou. Use &quot;Executar agora&quot; ou espere o horário agendado.</Card>;
  }
  return (
    <Card className="overflow-x-auto">
      <table className="w-full min-w-[820px] text-sm">
        <thead className="border-b border-line text-left text-xs text-faint">
          <tr>
            <th className="px-4 py-2 font-medium">Início</th>
            <th className="px-4 py-2 font-medium">Status</th>
            <th className="px-4 py-2 text-right font-medium">Linhas A / B</th>
            <th className="px-4 py-2 text-right font-medium">Analisados</th>
            <th className="px-4 py-2 text-right font-medium">Válidos</th>
            <th className="px-4 py-2 text-right font-medium">Não batem</th>
            <th className="px-4 py-2 text-right font-medium">Duração</th>
          </tr>
        </thead>
        <tbody>
          {runs.map((run) => (
            <tr key={run.id} className="border-b border-line align-top last:border-0">
              <td className="px-4 py-2.5">
                {formatDateTime(run.startedAt)}
                <p className="text-xs text-faint">{run.trigger === "MANUAL" ? "manual" : "agendada"}</p>
              </td>
              <td className="px-4 py-2.5">
                <RunStatusPill status={run.status} />
                {run.error ? <p className="mt-1 max-w-sm text-xs text-danger">{run.error}</p> : null}
                {run.truncated ? <p className="mt-1 text-xs text-warning">Limite de 10 mil achados atingido</p> : null}
              </td>
              <td className="px-4 py-2.5 text-right tabular-nums text-muted">
                {run.leftRows ?? "—"} / {run.rightRows ?? "—"}
              </td>
              <td className="px-4 py-2.5 text-right tabular-nums">{run.analyzed ?? "—"}</td>
              <td className="px-4 py-2.5 text-right tabular-nums text-success">{run.valid ?? "—"}</td>
              <td className="px-4 py-2.5 text-right tabular-nums">
                {run.divergences ?? "—"}
                {run.status === "SUCCEEDED" ? (
                  <p className="text-xs text-faint">
                    {run.newDivergences} nova(s) · {run.reappeared} voltou · {run.cleared} sumiu
                  </p>
                ) : null}
              </td>
              <td className="px-4 py-2.5 text-right tabular-nums text-muted">{formatDuration(run.durationMs)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}

async function EditForm({ orgId, projectId, rule }: { orgId: string; projectId: string; rule: IntegrityRule }) {
  const sources = await getDataSources(orgId, projectId);
  return (
    <RuleForm
      organizationId={orgId}
      projectId={projectId}
      rule={rule}
      sources={sources.map((s) => ({ id: s.id, name: s.name, type: s.type, columns: s.csv?.columns ?? null }))}
    />
  );
}

function ReadOnlySpec({ rule }: { rule: IntegrityRule }) {
  return (
    <Card className="flex flex-col gap-2 p-4 text-sm">
      <p>
        <span className="text-muted">Chave: </span>
        <span className="font-mono">{rule.spec.key.left}</span> ↔ <span className="font-mono">{rule.spec.key.right}</span>
      </p>
      {rule.spec.comparisons.map((c, index) => (
        <p key={index}>
          <span className="text-muted">{COMPARISON_TYPE[c.type].label}: </span>
          <span className="font-mono">{c.left}</span> ↔ <span className="font-mono">{c.right}</span>
          {c.tolerance != null ? <span className="text-faint"> (tolerância {c.tolerance})</span> : null}
          {c.toleranceMinutes != null ? <span className="text-faint"> (tolerância {c.toleranceMinutes} min)</span> : null}
        </p>
      ))}
    </Card>
  );
}
