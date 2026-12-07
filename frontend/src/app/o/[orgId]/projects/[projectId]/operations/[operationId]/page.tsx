import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { AlertTriangle, ArrowLeft, CheckCircle2, Circle, Clock, Copy, XCircle } from "lucide-react";
import { OperationStatusPill, SequenceStatusPill, TONE_TEXT, stepStateInfo } from "@/components/status";
import { Card, Skeleton, cn } from "@/components/ui";
import { getMembership, getOperation, getRequestTime } from "@/lib/data";
import { formatDateTime, formatDuration, formatRelative, formatTime } from "@/lib/format";
import { isAtLeast, type OperationDetail, type TimelineStep } from "@/lib/types";
import { PayloadToggle } from "./payload-toggle";

export const metadata: Metadata = { title: "Linha do tempo" };

/**
 * A tela que responde "o que aconteceu com ESTA venda?" (spec 6.4):
 *   1. resumo: status, duração, há quanto tempo está em silêncio;
 *   2. sequência esperada: quais etapas chegaram, atrasaram ou faltam;
 *   3. linha do tempo: cada evento, na ordem, com os tempos entre eles.
 */
export default function OperationPage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/operations/[operationId]">) {
  return (
    <Suspense fallback={<TimelineSkeleton />}>
      <OperationTimeline params={params} />
    </Suspense>
  );
}

async function OperationTimeline({
  params,
}: {
  params: Promise<{ orgId: string; projectId: string; operationId: string }>;
}) {
  const { orgId, projectId, operationId } = await params;
  const [operation, membership] = await Promise.all([
    getOperation(orgId, projectId, operationId),
    getMembership(orgId),
  ]);
  // Payload pode ter dado sensível: a API exige DEVELOPER ou acima (VIEWER não vê).
  const canSeePayload = isAtLeast(membership.role, "DEVELOPER");
  const { summary, steps } = operation.timeline;
  const now = await getRequestTime();

  return (
    <div className="flex flex-col gap-6">
      <div>
        <Link href={`/o/${orgId}/projects/${projectId}`} className="inline-flex items-center gap-1 text-sm text-muted hover:text-ink">
          <ArrowLeft className="h-4 w-4" /> Operações
        </Link>
        <div className="mt-2 flex flex-wrap items-center gap-3">
          <h2 className="font-mono text-lg font-semibold">{operation.correlationId}</h2>
          <span className="rounded border border-line px-1.5 py-0.5 text-xs text-muted">{operation.environment}</span>
          <OperationStatusPill status={summary.status} failureCount={summary.failureCount} />
          {operation.sequence ? <SequenceStatusPill status={operation.sequence.evaluation.status} /> : null}
        </div>
      </div>

      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <Stat label="Duração" value={formatDuration(summary.durationMs)} hint={`${summary.eventCount} eventos`} />
        <Stat
          label="Onde está"
          value={summary.lastStep.name}
          mono
          hint={`${summary.lastStep.source} · ${formatRelative(summary.lastStep.at, now)}`}
        />
        <Stat
          label="Sem eventos há"
          value={formatDuration(summary.silentForMs)}
          hint={`último às ${formatTime(summary.lastEventAt)}`}
        />
        <Stat
          label="Etapa mais lenta"
          value={summary.slowestStep ? formatDuration(summary.slowestStep.durationMs) : "—"}
          hint={summary.slowestStep ? `${summary.slowestStep.from} → ${summary.slowestStep.to}` : "uma etapa só"}
        />
      </div>

      {summary.firstFailure ? (
        <Card className="flex gap-3 border-danger/40 bg-danger/5 p-4">
          <XCircle className="mt-0.5 h-5 w-5 shrink-0 text-danger" />
          <div className="min-w-0 text-sm">
            <p className="font-medium text-danger">
              Primeira falha: <span className="font-mono">{summary.firstFailure.name}</span>{" "}
              <span className="font-normal text-muted">
                em {summary.firstFailure.source}, {formatDateTime(summary.firstFailure.at)}
              </span>
            </p>
            {summary.firstFailure.errorMessage ? (
              <p className="mt-1 break-words font-mono text-xs text-muted">{summary.firstFailure.errorMessage}</p>
            ) : null}
          </div>
        </Card>
      ) : null}

      {operation.sequence ? <SequencePanel sequence={operation.sequence} now={now} /> : null}

      <section>
        <h3 className="mb-3 text-sm font-semibold uppercase tracking-wide text-faint">Linha do tempo</h3>
        {operation.truncated ? (
          <p className="mb-3 text-xs text-warning">Mostrando os primeiros {steps.length} eventos desta operação.</p>
        ) : null}
        <ol className="relative">
          {steps.map((step, position) => (
            <TimelineItem
              key={step.id}
              step={step}
              last={position === steps.length - 1}
              canSeePayload={canSeePayload}
              organizationId={orgId}
              projectId={projectId}
            />
          ))}
        </ol>
      </section>
    </div>
  );
}

function Stat({ label, value, hint, mono }: { label: string; value: string; hint?: string; mono?: boolean }) {
  return (
    <Card className="p-3">
      <p className="text-xs text-faint">{label}</p>
      <p className={cn("mt-1 truncate text-base font-semibold", mono && "font-mono text-sm")} title={value}>
        {value}
      </p>
      {hint ? <p className="mt-0.5 truncate text-xs text-muted" title={hint}>{hint}</p> : null}
    </Card>
  );
}

function SequencePanel({ sequence, now }: { sequence: NonNullable<OperationDetail["sequence"]>; now: number }) {
  const { evaluation } = sequence;
  return (
    <section>
      <h3 className="mb-3 text-sm font-semibold uppercase tracking-wide text-faint">
        Sequência esperada · <span className="normal-case">{sequence.name}</span>
      </h3>
      <Card className="p-4">
        <ol className="flex flex-wrap items-stretch gap-2">
          {evaluation.steps.map((step, index) => {
            const info = stepStateInfo(step.state);
            const Icon =
              step.state === "DONE" ? CheckCircle2 : step.state === "MISSING" ? XCircle : step.state === "DONE_LATE" ? AlertTriangle : Circle;
            return (
              <li key={step.position} className="flex items-center gap-2">
                <div
                  className={cn(
                    "min-w-40 rounded-md border px-3 py-2",
                    step.state === "MISSING" ? "border-danger/50 bg-danger/5" : "border-line bg-canvas",
                  )}
                >
                  <div className="flex items-center gap-1.5">
                    <Icon className={cn("h-4 w-4", TONE_TEXT[info.tone])} />
                    <span className="font-mono text-xs">{step.eventName}</span>
                  </div>
                  <p className={cn("mt-1 text-xs", TONE_TEXT[info.tone])}>{info.label}</p>
                  <p className="text-xs text-faint">
                    {step.occurredAt
                      ? `às ${formatTime(step.occurredAt)}`
                      : step.deadline
                        ? `prazo ${formatRelative(step.deadline, now)}`
                        : "início"}
                  </p>
                </div>
                {index < evaluation.steps.length - 1 ? <span className="text-faint">→</span> : null}
              </li>
            );
          })}
        </ol>
        {evaluation.status === "STALLED" && evaluation.missingStep ? (
          <p className="mt-3 text-sm text-danger">
            A etapa <span className="font-mono">{evaluation.missingStep}</span> não chegou dentro do prazo. A operação
            está parada.
          </p>
        ) : null}
      </Card>
    </section>
  );
}

function TimelineItem({
  step,
  last,
  canSeePayload,
  organizationId,
  projectId,
}: {
  step: TimelineStep;
  last: boolean;
  canSeePayload: boolean;
  organizationId: string;
  projectId: string;
}) {
  const failed = step.status === "FAILURE";
  return (
    <li className="relative flex gap-4 pb-5">
      {/* A linha vertical que liga os eventos */}
      {!last ? <span className="absolute left-[11px] top-6 h-full w-px bg-line" aria-hidden="true" /> : null}
      <span
        className={cn(
          "relative z-10 mt-0.5 flex h-6 w-6 shrink-0 items-center justify-center rounded-full border",
          failed ? "border-danger/60 bg-danger/10 text-danger" : "border-success/50 bg-success/10 text-success",
        )}
      >
        {failed ? <XCircle className="h-3.5 w-3.5" /> : <CheckCircle2 className="h-3.5 w-3.5" />}
      </span>

      <div className="min-w-0 flex-1">
        <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
          <span className="font-mono text-sm font-medium">{step.name}</span>
          <span className="text-xs text-muted">{step.source}</span>
          <span className="text-xs tabular-nums text-faint">{formatTime(step.occurredAt)}</span>
          {step.sincePreviousMs !== null ? (
            <span className="inline-flex items-center gap-1 text-xs text-faint">
              <Clock className="h-3 w-3" />+{formatDuration(step.sincePreviousMs)}
            </span>
          ) : (
            <span className="text-xs text-faint">início</span>
          )}
          {step.duplicateCount > 0 ? (
            <span className="inline-flex items-center gap-1 text-xs text-warning" title="Mesmo eventId recebido de novo (ignorado na contagem)">
              <Copy className="h-3 w-3" />
              {step.duplicateCount} {step.duplicateCount === 1 ? "duplicata" : "duplicatas"}
            </span>
          ) : null}
          {step.deliveryDelayMs > 60_000 ? (
            <span className="text-xs text-warning" title="Tempo entre acontecer na origem e chegar à DevGuard">
              chegou {formatDuration(step.deliveryDelayMs)} depois
            </span>
          ) : null}
        </div>
        {step.errorMessage ? <p className="mt-1 break-words font-mono text-xs text-danger">{step.errorMessage}</p> : null}
        <p className="mt-0.5 font-mono text-[11px] text-faint">eventId {step.eventId}</p>
        {canSeePayload ? <PayloadToggle organizationId={organizationId} projectId={projectId} eventId={step.id} /> : null}
      </div>
    </li>
  );
}

function TimelineSkeleton() {
  return (
    <div className="flex flex-col gap-4">
      <Skeleton className="h-8 w-80" />
      <div className="grid gap-3 sm:grid-cols-4">
        {[0, 1, 2, 3].map((index) => (
          <Skeleton key={index} className="h-20" />
        ))}
      </div>
      <Skeleton className="h-64" />
    </div>
  );
}
