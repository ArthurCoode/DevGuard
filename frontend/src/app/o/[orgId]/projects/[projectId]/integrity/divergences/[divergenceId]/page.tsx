import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { ArrowLeft, Bot, EyeOff, User } from "lucide-react";
import { DivergenceStatusPill, SeverityPill } from "@/components/status";
import { Card, Skeleton } from "@/components/ui";
import { getDivergence, getMembers, getMembership } from "@/lib/data";
import { formatDateTime } from "@/lib/format";
import { DIVERGENCE_STATUS, DIVERGENCE_TYPE, EVENT_LABEL, severityChangeLabel } from "@/lib/integrity";
import { isAtLeast, type DivergenceDetail, type DivergenceEvent } from "@/lib/types";
import { DivergenceActions } from "./divergence-actions";

export const metadata: Metadata = { title: "Dado que não bate" };

/**
 * Detalhe de uma divergência (spec 7.7): o que foi encontrado, o valor em
 * cada fonte, o que a equipe pode fazer, e o histórico completo.
 */
export default function DivergencePage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/integrity/divergences/[divergenceId]">) {
  return (
    <Suspense fallback={<Skeleton className="h-96" />}>
      <Divergence params={params} />
    </Suspense>
  );
}

async function Divergence({ params }: { params: Promise<{ orgId: string; projectId: string; divergenceId: string }> }) {
  const { orgId, projectId, divergenceId } = await params;
  const [membership, detail] = await Promise.all([getMembership(orgId), getDivergence(orgId, projectId, divergenceId)]);
  const d = detail.divergence;
  const canAct = isAtLeast(membership.role, "DEVELOPER");
  // Só quem pode agir precisa da lista de membros (para o select de responsável).
  const assignable = canAct
    ? (await getMembers(orgId)).filter((m) => isAtLeast(m.role, "DEVELOPER")).map((m) => ({ id: m.userId, name: m.name }))
    : [];
  const base = `/o/${orgId}/projects/${projectId}/integrity`;

  return (
    <div className="flex flex-col gap-5">
      <div>
        <Link href={base} className="mb-2 inline-flex items-center gap-1 text-sm text-muted hover:text-ink">
          <ArrowLeft className="h-4 w-4" /> Dados que não batem
        </Link>
        <div className="flex flex-wrap items-center gap-2">
          <h2 className="text-lg font-semibold">{DIVERGENCE_TYPE[d.type].label}</h2>
          <span className="font-mono text-lg text-muted">· {d.recordKey}</span>
          <SeverityPill severity={d.severity} />
          <DivergenceStatusPill status={d.status} />
        </div>
        <p className="mt-1 text-sm text-muted">
          {d.message} Regra{" "}
          <Link href={`${base}/rules/${d.ruleId}`} className="text-ink hover:text-link">
            {d.ruleName}
          </Link>
          .
        </p>
      </div>

      <div className="grid gap-5 lg:grid-cols-[1fr_320px]">
        <div className="flex flex-col gap-5">
          <Values detail={detail} />
          <section>
            <h3 className="mb-3 text-sm font-semibold uppercase tracking-wide text-faint">Histórico</h3>
            <Timeline events={detail.events} />
          </section>
        </div>

        <aside className="flex flex-col gap-4">
          <Card className="flex flex-col gap-2 p-4 text-sm">
            <Info label="Identificada em" value={formatDateTime(d.firstSeenAt)} />
            <Info label="Vista por último" value={formatDateTime(d.lastSeenAt)} />
            <Info label="Execuções seguidas" value={String(d.occurrenceCount)} />
            <Info label="Na última execução" value={d.stillPresent ? "presente" : `não encontrada (${formatDateTime(d.clearedAt)})`} />
            {detail.resolvedAt ? (
              <Info label={d.status === "IGNORED" ? "Ignorada por" : "Resolvida por"} value={`${detail.resolvedBy?.name ?? "—"} · ${formatDateTime(detail.resolvedAt)}`} />
            ) : null}
          </Card>
          {detail.resolutionNote ? (
            <Card className="p-4 text-sm">
              <p className="text-xs text-faint">Justificativa</p>
              <p className="mt-1 whitespace-pre-wrap">{detail.resolutionNote}</p>
            </Card>
          ) : null}
          {canAct ? (
            <DivergenceActions
              organizationId={orgId}
              projectId={projectId}
              divergenceId={d.id}
              status={d.status}
              severity={d.severity}
              assigneeId={d.assignee?.id ?? null}
              assignable={assignable}
            />
          ) : (
            <Card className="p-4 text-sm text-muted">
              Responsável: {d.assignee?.name ?? "ninguém"}. Seu papel permite acompanhar, não alterar.
            </Card>
          )}
        </aside>
      </div>
    </div>
  );
}

/** Lado a lado: o que cada fonte diz. Para VIEWER, os valores não vêm da API. */
function Values({ detail }: { detail: DivergenceDetail }) {
  const d = detail.divergence;
  if (d.valuesHidden) {
    return (
      <Card className="flex items-center gap-2 p-4 text-sm text-muted">
        <EyeOff className="h-4 w-4" /> Os valores das fontes podem conter dados de clientes e ficam visíveis a partir do papel
        Desenvolvedor.
      </Card>
    );
  }
  if (d.type === "MISSING_IN_RIGHT" || d.type === "MISSING_IN_LEFT") {
    return (
      <Card className="p-4 text-sm">
        O registro <span className="font-mono">{d.recordKey}</span> existe na fonte {d.type === "MISSING_IN_RIGHT" ? "A" : "B"} e não foi
        encontrado na fonte {d.type === "MISSING_IN_RIGHT" ? "B" : "A"}.
      </Card>
    );
  }
  if (d.type === "DUPLICATE") {
    return (
      <Card className="p-4 text-sm">
        Na <strong>{d.field}</strong>, o identificador <span className="font-mono">{d.recordKey}</span> aparece {d.leftValue} vezes.
      </Card>
    );
  }
  return (
    <Card className="overflow-hidden">
      <p className="border-b border-line px-4 py-2 text-xs text-faint">
        Campo <span className="font-mono text-ink">{d.field}</span>
      </p>
      <div className="grid grid-cols-2 divide-x divide-line">
        {[
          ["Fonte A", d.leftValue],
          ["Fonte B", d.rightValue],
        ].map(([label, value]) => (
          <div key={label} className="p-4">
            <p className="text-xs text-faint">{label}</p>
            <p className="mt-1 break-all font-mono text-base">{value === null || value === "" ? <span className="text-faint">(vazio)</span> : value}</p>
          </div>
        ))}
      </div>
    </Card>
  );
}

function Timeline({ events }: { events: DivergenceEvent[] }) {
  return (
    <ol className="relative flex flex-col gap-4 border-l border-line pl-5">
      {[...events].reverse().map((event) => (
        <li key={event.id} className="relative">
          <span className="absolute -left-[29px] flex h-4 w-4 items-center justify-center rounded-full bg-surface-2 text-faint">
            {event.actor ? <User className="h-2.5 w-2.5" /> : <Bot className="h-2.5 w-2.5" />}
          </span>
          <p className="text-sm">
            <span className="font-medium">{event.actor?.name ?? "DevGuard"}</span>{" "}
            <span className="text-muted">{EVENT_LABEL[event.action] ?? event.action}</span>
            {event.action === "ASSIGNED" && event.note ? <span className="font-medium"> {event.note}</span> : null}
            {event.toStatus && event.action !== "DETECTED" ? (
              <span className="text-muted">
                {" "}
                {event.fromStatus ? `${DIVERGENCE_STATUS[event.fromStatus].label} → ` : ""}
                {DIVERGENCE_STATUS[event.toStatus].label}
              </span>
            ) : null}
            {event.action === "SEVERITY_CHANGED" ? <span className="text-muted"> ({severityChangeLabel(event.note)})</span> : null}
          </p>
          {event.note && ["STATUS_CHANGED", "COMMENTED"].includes(event.action) ? (
            <p className="mt-1 whitespace-pre-wrap rounded-md border border-line bg-surface px-3 py-2 text-sm">{event.note}</p>
          ) : null}
          <p className="mt-0.5 text-xs text-faint">{formatDateTime(event.createdAt)}</p>
        </li>
      ))}
    </ol>
  );
}

function Info({ label, value }: { label: string; value: string }) {
  return (
    <p className="flex justify-between gap-3">
      <span className="text-faint">{label}</span>
      <span className="text-right">{value}</span>
    </p>
  );
}
