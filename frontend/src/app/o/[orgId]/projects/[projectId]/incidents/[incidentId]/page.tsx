import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { ArrowLeft, Bell, Bot, CheckCircle2, Database, GitPullRequest, Lightbulb, Lock, ScanSearch, User } from "lucide-react";
import { ConfidencePill, IncidentStatusPill, Pill, RiskPill, SeverityPill } from "@/components/status";
import { formatLeadTime } from "@/lib/changes";
import { Card, Skeleton, cn } from "@/components/ui";
import { getIncident, getMembers, getMembership } from "@/lib/data";
import { formatDateTime } from "@/lib/format";
import { INCIDENT_EVENT, INCIDENT_STATUS, SIGNAL_KIND } from "@/lib/incidents";
import { DIVERGENCE_TYPE, severityChangeLabel } from "@/lib/integrity";
import { isAtLeast, type Hypothesis, type IncidentDetail, type IncidentEvent, type IncidentSignal, type RecentChange } from "@/lib/types";
import { IncidentActions } from "./incident-actions";

export const metadata: Metadata = { title: "Problema" };

export default function IncidentPage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/incidents/[incidentId]">) {
  return (
    <Suspense fallback={<Skeleton className="h-96" />}>
      <IncidentView params={params} />
    </Suspense>
  );
}

async function IncidentView({ params }: { params: Promise<{ orgId: string; projectId: string; incidentId: string }> }) {
  const { orgId, projectId, incidentId } = await params;
  const [membership, detail] = await Promise.all([getMembership(orgId), getIncident(orgId, projectId, incidentId)]);
  const incident = detail.incident;
  const canAct = isAtLeast(membership.role, "DEVELOPER");
  const assignable = canAct
    ? (await getMembers(orgId)).filter((m) => isAtLeast(m.role, "DEVELOPER")).map((m) => ({ id: m.userId, name: m.name }))
    : [];
  const projectBase = `/o/${orgId}/projects/${projectId}`;

  return (
    <div className="flex flex-col gap-5">
      <div>
        <Link href={`${projectBase}/incidents`} className="mb-2 inline-flex items-center gap-1 text-sm text-muted hover:text-ink">
          <ArrowLeft className="h-4 w-4" /> Problemas
        </Link>
        <div className="flex flex-wrap items-center gap-2">
          <span className="font-mono text-lg font-semibold text-muted">{incident.key}</span>
          <h2 className="text-lg font-semibold">{incident.title}</h2>
        </div>
        <div className="mt-2 flex flex-wrap items-center gap-2 text-sm">
          <SeverityPill severity={incident.severity} />
          {detail.severityLocked ? (
            <span className="inline-flex items-center gap-1 text-xs text-faint" title="Ajustada à mão: sinais novos não mudam a gravidade.">
              <Lock className="h-3 w-3" /> gravidade ajustada
            </span>
          ) : null}
          <IncidentStatusPill status={incident.status} />
          <span className="text-muted">· {INCIDENT_STATUS[incident.status].help}</span>
        </div>
      </div>

      <div className="grid gap-5 lg:grid-cols-[1fr_320px]">
        <div className="flex min-w-0 flex-col gap-6">
          {incident.status === "RESOLVED" && detail.rootCause ? <Resolution detail={detail} /> : null}
          <Diagnosis detail={detail} />
          {detail.recentChanges.length > 0 ? <RecentChanges changes={detail.recentChanges} projectBase={projectBase} /> : null}
          <section>
            <h3 className="mb-3 text-sm font-semibold uppercase tracking-wide text-faint">Sinais ({detail.signals.length})</h3>
            <ul className="flex flex-col gap-2">
              {detail.signals.map((signal) => (
                <li key={signal.id}>
                  <SignalCard signal={signal} projectBase={projectBase} />
                </li>
              ))}
            </ul>
          </section>
          <section>
            <h3 className="mb-3 text-sm font-semibold uppercase tracking-wide text-faint">Linha do tempo</h3>
            <Timeline events={detail.events} />
          </section>
        </div>

        <aside className="flex flex-col gap-4">
          <Card className="flex flex-col gap-2 p-4 text-sm">
            <Info label="Aberto em" value={formatDateTime(incident.openedAt)} />
            <Info label="Último sinal" value={formatDateTime(incident.lastSignalAt)} />
            <Info label="Assumido em" value={detail.acknowledgedAt ? formatDateTime(detail.acknowledgedAt) : "—"} />
            <Info label="Mitigado em" value={detail.mitigatedAt ? formatDateTime(detail.mitigatedAt) : "—"} />
            {incident.resolvedAt ? (
              <Info label="Resolvido" value={`${detail.resolvedBy?.name ?? "—"} · ${formatDateTime(incident.resolvedAt)}`} />
            ) : null}
          </Card>
          {canAct ? (
            <Suspense fallback={<Skeleton className="h-64" />}>
              {/* key={status}: quando o status muda, o painel é recriado (campos limpos e o próximo passo sugerido), sem useEffect. */}
              <IncidentActions
                key={incident.status}
                organizationId={orgId}
                projectId={projectId}
                incidentId={incident.id}
                status={incident.status}
                severity={incident.severity}
                assigneeId={incident.assignee?.id ?? null}
                assignable={assignable}
                activeSignals={incident.activeSignals}
              />
            </Suspense>
          ) : (
            <Card className="p-4 text-sm text-muted">
              Responsável: {incident.assignee?.name ?? "ninguém"}. Seu papel permite acompanhar, não alterar.
            </Card>
          )}
        </aside>
      </div>
    </div>
  );
}

function Resolution({ detail }: { detail: IncidentDetail }) {
  return (
    <Card className="border-success/30 bg-success/5 p-4 text-sm">
      <p className="flex items-center gap-2 font-medium text-success">
        <CheckCircle2 className="h-4 w-4" /> Resolvido
      </p>
      <p className="mt-3 text-xs text-faint">Causa raiz</p>
      <p className="whitespace-pre-wrap">{detail.rootCause}</p>
      <p className="mt-3 text-xs text-faint">O que foi feito</p>
      <p className="whitespace-pre-wrap">{detail.resolutionSummary}</p>
    </Card>
  );
}

function Diagnosis({ detail }: { detail: IncidentDetail }) {
  const { hypotheses, observations } = detail.diagnosis;
  return (
    <section>
      <h3 className="mb-1 flex items-center gap-2 text-sm font-semibold uppercase tracking-wide text-faint">
        <ScanSearch className="h-4 w-4" /> Diagnóstico provável
      </h3>
      <p className="mb-3 text-xs text-faint">
        Calculado por regras a partir dos sinais: sintomas de origens diferentes apontando para a mesma causa aumentam a confiança.
      </p>
      {observations.length > 0 ? (
        <ul className="mb-3 flex flex-col gap-1 text-sm text-muted">
          {observations.map((observation) => (
            <li key={observation} className="flex items-start gap-2">
              <Lightbulb className="mt-0.5 h-4 w-4 shrink-0 text-warning" /> {observation}
            </li>
          ))}
        </ul>
      ) : null}
      {hypotheses.length === 0 ? (
        <Card className="p-4 text-sm text-muted">Nenhum padrão conhecido nestes sinais. Comece pelo primeiro sintoma.</Card>
      ) : (
        <div className="flex flex-col gap-2">
          {hypotheses.map((hypothesis, index) => (
            <HypothesisCard key={hypothesis.code} hypothesis={hypothesis} open={index === 0} />
          ))}
        </div>
      )}
    </section>
  );
}

function RecentChanges({ changes, projectBase }: { changes: RecentChange[]; projectBase: string }) {
  return (
    <section>
      <h3 className="mb-1 flex items-center gap-2 text-sm font-semibold uppercase tracking-wide text-faint">
        <GitPullRequest className="h-4 w-4" /> Mudanças antes do problema
      </h3>
      <p className="mb-3 text-xs text-faint">Pull Requests integrados nas 24 horas anteriores ao primeiro sinal, do mais recente ao mais antigo.</p>
      <ul className="flex flex-col gap-2">
        {changes.map((change) => (
          <li key={change.id}>
            <Link href={`${projectBase}/changes/${change.id}`} className="group block">
              <Card className="flex flex-wrap items-center gap-3 p-3 transition-colors group-hover:border-line-strong">
                <span className="font-mono text-sm font-semibold text-muted">#{change.number}</span>
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-medium group-hover:text-link">{change.title}</p>
                  <p className="mt-0.5 text-xs text-faint">
                    integrado {formatLeadTime(change.minutesBeforeFirstSignal)} do primeiro sinal
                    {change.author ? ` · ${change.author}` : ""}
                  </p>
                </div>
                <RiskPill level={change.riskLevel} score={change.riskScore} />
              </Card>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}

function HypothesisCard({ hypothesis, open }: { hypothesis: Hypothesis; open: boolean }) {
  return (
    <details open={open} className="group rounded-lg border border-line bg-surface open:border-line-strong">
      <summary className="flex cursor-pointer list-none flex-wrap items-center gap-2 px-4 py-3">
        <span className="font-medium">{hypothesis.title}</span>
        <ConfidencePill confidence={hypothesis.confidence} />
        <span className="ml-auto text-xs text-faint group-open:hidden">ver detalhes</span>
      </summary>
      <div className="flex flex-col gap-3 border-t border-line px-4 py-3 text-sm">
        <p className="text-muted">{hypothesis.explanation}</p>
        <div>
          <p className="mb-1 text-xs text-faint">Evidências</p>
          <ul className="flex flex-wrap gap-1.5">
            {hypothesis.evidence.map((evidence) => (
              <li key={evidence.signalId}>
                <Pill tone={evidence.active ? "warn" : "neutral"}>{evidence.title}</Pill>
              </li>
            ))}
          </ul>
        </div>
        <div>
          <p className="mb-1 text-xs text-faint">O que conferir primeiro</p>
          <ol className="flex list-decimal flex-col gap-1 pl-5">
            {hypothesis.checks.map((check) => (
              <li key={check}>{check}</li>
            ))}
          </ol>
        </div>
      </div>
    </details>
  );
}

function SignalCard({ signal, projectBase }: { signal: IncidentSignal; projectBase: string }) {
  const Icon = signal.kind === "ALERT" ? Bell : Database;
  const href =
    signal.kind === "ALERT"
      ? `${projectBase}/alerts`
      : signal.kind === "DIVERGENCES"
        ? `${projectBase}/integrity?ruleId=${signal.integrityRuleId}`
        : `${projectBase}/integrity/rules/${signal.integrityRuleId}`;
  return (
    <Card className={cn("flex items-start gap-3 p-3", !signal.active && "opacity-70")}>
      <Icon className="mt-0.5 h-4 w-4 shrink-0 text-muted" />
      <div className="min-w-0 flex-1">
        <p className="text-sm font-medium">{signal.title}</p>
        <p className="mt-0.5 text-xs text-faint">
          {SIGNAL_KIND[signal.kind]} · {formatDateTime(signal.occurredAt)}
          {signal.divergenceTypes.length > 0 ? ` · ${signal.divergenceTypes.map((t) => DIVERGENCE_TYPE[t].short).join(", ")}` : ""}
        </p>
      </div>
      <div className="flex shrink-0 flex-col items-end gap-1">
        {signal.active ? <Pill tone="bad">acontecendo</Pill> : <Pill tone="ok">normalizado</Pill>}
        {signal.integrityRuleId || signal.kind === "ALERT" ? (
          <Link href={href} className="text-xs text-link hover:underline">
            ver origem →
          </Link>
        ) : null}
      </div>
    </Card>
  );
}

function Timeline({ events }: { events: IncidentEvent[] }) {
  return (
    <ol className="relative flex flex-col gap-4 border-l border-line pl-5">
      {[...events].reverse().map((event) => (
        <li key={event.id} className="relative">
          <span className="absolute -left-[29px] flex h-4 w-4 items-center justify-center rounded-full bg-surface-2 text-faint">
            {event.actor ? <User className="h-2.5 w-2.5" /> : <Bot className="h-2.5 w-2.5" />}
          </span>
          <p className="text-sm">
            <span className="font-medium">{event.actor?.name ?? "DevGuard"}</span>{" "}
            <span className="text-muted">{INCIDENT_EVENT[event.action] ?? event.action}</span>
            {event.action === "ASSIGNED" && event.note ? <span className="font-medium"> {event.note}</span> : null}
            {event.action === "STATUS_CHANGED" && event.toStatus ? (
              <span className="text-muted">
                {" "}
                {event.fromStatus ? `${INCIDENT_STATUS[event.fromStatus].label} → ` : ""}
                {INCIDENT_STATUS[event.toStatus].label}
              </span>
            ) : null}
            {event.action === "SEVERITY_CHANGED" ? <span className="text-muted"> ({severityChangeLabel(event.note)})</span> : null}
          </p>
          {event.note && ["OPENED", "SIGNAL_ATTACHED", "SEVERITY_RAISED", "STATUS_CHANGED", "COMMENTED"].includes(event.action) ? (
            <p
              className={cn(
                "mt-1 whitespace-pre-wrap text-sm",
                ["STATUS_CHANGED", "COMMENTED"].includes(event.action) && event.actor
                  ? "rounded-md border border-line bg-surface px-3 py-2"
                  : "text-muted",
              )}
            >
              {event.note}
            </p>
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
