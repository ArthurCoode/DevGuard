import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { ArrowRight, ListChecks, Plus } from "lucide-react";
import { RunStatusPill } from "@/components/status";
import { Badge, Card, Skeleton } from "@/components/ui";
import { getIntegrityRules, getIntegrityRuns, getMembership, getRequestTime } from "@/lib/data";
import { formatRelative } from "@/lib/format";
import { frequencyLabel } from "@/lib/integrity";
import { isAtLeast, type IntegrityRule } from "@/lib/types";
import { RunNowButton, ToggleRuleButton } from "./rule-buttons";

export const metadata: Metadata = { title: "Regras de integridade" };

export default function RulesPage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/integrity/rules">) {
  return (
    <Suspense fallback={<Skeleton className="h-64" />}>
      <Rules params={params} />
    </Suspense>
  );
}

async function Rules({ params }: { params: Promise<{ orgId: string; projectId: string }> }) {
  const { orgId, projectId } = await params;
  const [membership, rules, now] = await Promise.all([getMembership(orgId), getIntegrityRules(orgId, projectId), getRequestTime()]);
  const canManage = isAtLeast(membership.role, "ADMIN");
  const base = `/o/${orgId}/projects/${projectId}/integrity/rules`;

  return (
    <div className="flex flex-col gap-4">
      {canManage ? (
        <div className="flex justify-end">
          <Link
            href={`${base}/new`}
            className="inline-flex h-9 items-center gap-2 rounded-md bg-accent px-3.5 text-sm font-medium text-accent-ink hover:bg-accent-strong"
          >
            <Plus className="h-4 w-4" /> Nova regra
          </Link>
        </div>
      ) : null}

      {rules.length === 0 ? (
        <Card className="flex flex-col items-center gap-2 px-6 py-10 text-center">
          <ListChecks className="h-8 w-8 text-faint" />
          <p className="font-medium">Nenhuma regra de integridade</p>
          <p className="max-w-md text-sm text-muted">
            Uma regra diz o que deve &quot;bater&quot; entre duas fontes. Exemplo: todo pedido pago no checkout existe no ERP com o
            mesmo valor e o mesmo status.
          </p>
        </Card>
      ) : (
        <ul className="flex flex-col gap-2">
          {rules.map((rule) => (
            <li key={rule.id}>
              <Card className="flex flex-wrap items-center gap-4 p-4">
                <div className="min-w-0 flex-1">
                  <div className="flex items-center gap-2">
                    <Link href={`${base}/${rule.id}`} className="font-medium hover:text-accent">
                      {rule.name}
                    </Link>
                    {rule.enabled ? null : <Badge>Pausada</Badge>}
                  </div>
                  <p className="mt-1 flex flex-wrap items-center gap-1.5 text-xs text-muted">
                    <SideLabel side={rule.left} /> <ArrowRight className="h-3 w-3" /> <SideLabel side={rule.right} />
                    <span className="text-faint">· {rule.spec.comparisons.length} campo(s) · {frequencyLabel(rule.frequencyMinutes).toLowerCase()}</span>
                  </p>
                </div>
                <Suspense fallback={<Skeleton className="h-6 w-40" />}>
                  <LastRun orgId={orgId} projectId={projectId} ruleId={rule.id} now={now} />
                </Suspense>
                {canManage ? (
                  <span className="flex items-center gap-1">
                    <RunNowButton organizationId={orgId} projectId={projectId} ruleId={rule.id} compact />
                    <ToggleRuleButton organizationId={orgId} projectId={projectId} ruleId={rule.id} enabled={rule.enabled} />
                  </span>
                ) : null}
              </Card>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function SideLabel({ side }: { side: IntegrityRule["left"] }) {
  return (
    <span>
      {side.source.name}
      {side.table ? <span className="font-mono text-faint"> · {side.table}</span> : null}
    </span>
  );
}

/** Cada regra busca a SUA última execução, dentro do próprio Suspense: a lista aparece antes. */
async function LastRun({ orgId, projectId, ruleId, now }: { orgId: string; projectId: string; ruleId: string; now: number }) {
  const [last] = await getIntegrityRuns(orgId, projectId, ruleId, 1);
  if (!last) return <span className="text-xs text-faint">Nunca executada</span>;
  return (
    <span className="flex items-center gap-2 text-xs text-muted">
      <RunStatusPill status={last.status} />
      {last.status === "SUCCEEDED" ? `${last.divergences} divergência(s)` : null}
      <span className="text-faint">{formatRelative(last.startedAt, now)}</span>
    </span>
  );
}
