import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { GitBranch, Pencil, Plus } from "lucide-react";
import { Badge, buttonClasses, Card, EmptyState, Skeleton } from "@/components/ui";
import { getMembership, getSequences } from "@/lib/data";
import { formatSeconds } from "@/lib/format";
import { isAtLeast } from "@/lib/types";
import { ToggleSequenceButton } from "./sequence-buttons";

export const metadata: Metadata = { title: "Fluxos esperados" };

/**
 * Sequências esperadas (spec 6.5): "depois do pedido, o pagamento tem que
 * chegar em até 2 min e a nota fiscal em até 5 min". É com elas que o
 * DevGuard descobre eventos AUSENTES — algo que não chegou.
 */
export default function SequencesPage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/sequences">) {
  return (
    <Suspense fallback={<Skeleton className="h-64" />}>
      <Sequences params={params} />
    </Suspense>
  );
}

async function Sequences({ params }: { params: Promise<{ orgId: string; projectId: string }> }) {
  const { orgId, projectId } = await params;
  const [membership, sequences] = await Promise.all([getMembership(orgId), getSequences(orgId, projectId)]);
  const canManage = isAtLeast(membership.role, "ADMIN");
  const base = `/o/${orgId}/projects/${projectId}/sequences`;

  return (
    <div className="flex flex-col gap-4">
      {/* A explicação do que é um fluxo agora fica na caixa de ajuda do topo (glossário). */}
      <div className="flex flex-wrap items-center justify-end gap-3">
        {canManage ? (
          <Link
            href={`${base}/new`}
            className={buttonClasses("primary")}
          >
            <Plus className="h-4 w-4" /> Novo fluxo esperado
          </Link>
        ) : null}
      </div>

      {sequences.length === 0 ? (
        <EmptyState icon={<GitBranch />} title="Nenhum fluxo esperado ainda">
          Sem um fluxo, a DevGuard mostra o que chegou, mas não sabe o que <em>deveria</em> ter chegado. Exemplo: &quot;depois do
          pedido criado, o pagamento precisa chegar em até 5 minutos&quot;.
        </EmptyState>
      ) : (
        <ul className="flex flex-col gap-3">
          {sequences.map((sequence) => (
            <li key={sequence.id}>
              <Card className="p-4">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div className="flex items-center gap-2">
                    <span className="font-medium">{sequence.name}</span>
                    {sequence.enabled ? <Badge tone="accent">Ativo</Badge> : <Badge>Pausado</Badge>}
                  </div>
                  {canManage ? (
                    <div className="flex items-center gap-1">
                      <ToggleSequenceButton
                        organizationId={orgId}
                        projectId={projectId}
                        sequenceId={sequence.id}
                        enabled={sequence.enabled}
                      />
                      <Link
                        href={`${base}/${sequence.id}`}
                        className="inline-flex h-7 items-center gap-1 rounded-md px-2 text-xs text-muted hover:bg-surface-2 hover:text-ink"
                      >
                        <Pencil className="h-3.5 w-3.5" /> Editar
                      </Link>
                    </div>
                  ) : null}
                </div>
                <ol className="mt-3 flex flex-wrap items-center gap-2" aria-label={`Etapas de ${sequence.name}`}>
                  {sequence.steps.map((step, index) => (
                    <li key={step.position} className="flex items-center gap-2">
                      <span className="rounded-md border border-line bg-canvas px-2 py-1">
                        <span className="font-mono text-xs">{step.event}</span>
                        <span className="ml-2 text-xs text-faint">
                          {index === 0 ? "gatilho" : `≤ ${formatSeconds(step.withinSeconds)}`}
                        </span>
                      </span>
                      {index < sequence.steps.length - 1 ? <span className="text-faint">→</span> : null}
                    </li>
                  ))}
                </ol>
              </Card>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
