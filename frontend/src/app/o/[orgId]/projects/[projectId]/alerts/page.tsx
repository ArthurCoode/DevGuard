import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { BellOff, BellRing, CheckCircle2 } from "lucide-react";
import { Badge, Card, Skeleton } from "@/components/ui";
import { getAlertRules, getAlerts, getMembership, getRequestTime } from "@/lib/data";
import { formatDateTime, formatRelative, formatSeconds } from "@/lib/format";
import { isAtLeast, type Alert } from "@/lib/types";
import { CreateRuleForm, RuleActions } from "./alert-rules-client";

export const metadata: Metadata = { title: "Alertas" };

/**
 * Alertas (spec 6.7). Três blocos, do mais urgente ao menos:
 *   1. o que está acontecendo AGORA (alertas abertos);
 *   2. as regras que geram os alertas;
 *   3. o histórico do que já foi resolvido.
 * Cada bloco tem seu <Suspense>: um não espera o outro.
 */
export default function AlertsPage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/alerts">) {
  return (
    <div className="flex flex-col gap-8">
      <section>
        <h3 className="mb-3 text-sm font-semibold uppercase tracking-wide text-faint">Abertos agora</h3>
        <Suspense fallback={<Skeleton className="h-24" />}>
          <OpenAlerts params={params} />
        </Suspense>
      </section>
      <section>
        <h3 className="mb-3 text-sm font-semibold uppercase tracking-wide text-faint">Regras</h3>
        <Suspense fallback={<Skeleton className="h-40" />}>
          <Rules params={params} />
        </Suspense>
      </section>
      <section>
        <h3 className="mb-3 text-sm font-semibold uppercase tracking-wide text-faint">Resolvidos recentemente</h3>
        <Suspense fallback={<Skeleton className="h-24" />}>
          <ResolvedAlerts params={params} />
        </Suspense>
      </section>
    </div>
  );
}

type Params = { params: Promise<{ orgId: string; projectId: string }> };

async function OpenAlerts({ params }: Params) {
  const { orgId, projectId } = await params;
  const [alerts, now] = await Promise.all([getAlerts(orgId, projectId, "open"), getRequestTime()]);

  if (alerts.length === 0) {
    return (
      <Card className="flex items-center gap-3 p-4 text-sm text-muted">
        <CheckCircle2 className="h-5 w-5 text-success" /> Nenhum alerta aberto. Tudo dentro do esperado.
      </Card>
    );
  }
  const operationsHref = `/o/${orgId}/projects/${projectId}`;
  return (
    <ul className="flex flex-col gap-2">
      {alerts.map((alert) => (
        <li key={alert.id}>
          <Card className="flex gap-3 border-danger/40 bg-danger/5 p-4">
            <BellRing className="mt-0.5 h-5 w-5 shrink-0 text-danger" />
            <div className="min-w-0 flex-1">
              <p className="font-medium">{alert.title}</p>
              <p className="mt-1 text-xs text-muted">
                Regra “{alert.ruleName}” · aberto {formatRelative(alert.openedAt, now)} · confirmado em{" "}
                {alert.occurrenceCount} {alert.occurrenceCount === 1 ? "avaliação" : "avaliações seguidas"}
              </p>
              <Samples alert={alert} operationsHref={operationsHref} />
            </div>
          </Card>
        </li>
      ))}
    </ul>
  );
}

/** Para "operações paradas", a API manda exemplos: viram links para a busca. */
function Samples({ alert, operationsHref }: { alert: Alert; operationsHref: string }) {
  const samples = alert.details?.sampleCorrelationIds ?? [];
  if (samples.length === 0) return null;
  return (
    <p className="mt-2 flex flex-wrap items-center gap-1.5 text-xs text-muted">
      Exemplos:
      {samples.map((id) => (
        <Link
          key={id}
          href={`${operationsHref}?correlationId=${encodeURIComponent(id)}`}
          className="rounded border border-line bg-canvas px-1.5 py-0.5 font-mono text-ink hover:border-accent"
        >
          {id}
        </Link>
      ))}
    </p>
  );
}

async function Rules({ params }: Params) {
  const { orgId, projectId } = await params;
  const [membership, rules] = await Promise.all([getMembership(orgId), getAlertRules(orgId, projectId)]);
  const canManage = isAtLeast(membership.role, "ADMIN");

  return (
    <div className="flex flex-col gap-3">
      {canManage ? <CreateRuleForm organizationId={orgId} projectId={projectId} /> : null}
      {rules.length === 0 ? (
        <Card className="flex items-center gap-3 p-4 text-sm text-muted">
          <BellOff className="h-5 w-5 text-faint" />
          Nenhuma regra de alerta ainda. Sem regras, ninguém é avisado quando algo dá errado — crie a primeira acima.
        </Card>
      ) : (
        <Card className="overflow-x-auto">
          <table className="w-full min-w-[640px] text-sm">
            <thead className="border-b border-line text-left text-xs text-faint">
              <tr>
                <th className="px-4 py-2 font-medium">Regra</th>
                <th className="px-4 py-2 font-medium">Dispara quando</th>
                <th className="px-4 py-2 font-medium">Status</th>
                <th className="px-4 py-2" />
              </tr>
            </thead>
            <tbody>
              {rules.map((rule) => (
                <tr key={rule.id} className="border-b border-line last:border-0">
                  <td className="px-4 py-2.5 font-medium">{rule.name}</td>
                  <td className="px-4 py-2.5 text-muted">{describeRule(rule.type, rule.threshold, rule.windowMinutes)}</td>
                  <td className="px-4 py-2.5">{rule.enabled ? <Badge tone="accent">Ativa</Badge> : <Badge>Pausada</Badge>}</td>
                  <td className="px-4 py-2.5 text-right">
                    {canManage ? <RuleActions organizationId={orgId} projectId={projectId} rule={rule} /> : null}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}
      <p className="text-xs text-faint">
        As regras são avaliadas a cada minuto. Você recebe e-mail quando um alerta abre e quando ele é resolvido — nunca
        um por minuto enquanto o problema continua.
      </p>
    </div>
  );
}

function describeRule(type: Alert["type"], threshold: number, windowMinutes: number): string {
  const window = formatSeconds(windowMinutes * 60);
  switch (type) {
    case "NO_EVENTS":
      return `nenhum evento em ${window}`;
    case "OPERATIONS_STALLED":
      return `≥ ${threshold} ${threshold === 1 ? "operação parada" : "operações paradas"} em ${window}`;
    case "FAILURE_SPIKE":
      return `≥ ${threshold} ${threshold === 1 ? "falha" : "falhas"} em ${window}`;
    case "REJECTED_EVENTS":
      return `≥ ${threshold} ${threshold === 1 ? "evento rejeitado" : "eventos rejeitados"} em ${window}`;
  }
}

async function ResolvedAlerts({ params }: Params) {
  const { orgId, projectId } = await params;
  const alerts = (await getAlerts(orgId, projectId, "resolved")).slice(0, 20);

  if (alerts.length === 0) {
    return <p className="text-sm text-muted">Nenhum alerta resolvido ainda.</p>;
  }
  return (
    <Card className="overflow-x-auto">
      <table className="w-full min-w-[640px] text-sm">
        <thead className="border-b border-line text-left text-xs text-faint">
          <tr>
            <th className="px-4 py-2 font-medium">Alerta</th>
            <th className="px-4 py-2 font-medium">Regra</th>
            <th className="px-4 py-2 font-medium">Abriu</th>
            <th className="px-4 py-2 text-right font-medium">Durou</th>
          </tr>
        </thead>
        <tbody>
          {alerts.map((alert) => (
            <tr key={alert.id} className="border-b border-line last:border-0">
              <td className="px-4 py-2.5">{alert.title}</td>
              <td className="px-4 py-2.5 text-muted">{alert.ruleName}</td>
              <td className="px-4 py-2.5 text-muted">{formatDateTime(alert.openedAt)}</td>
              <td className="px-4 py-2.5 text-right tabular-nums text-muted">
                {alert.resolvedAt ? formatSeconds(Math.round((Date.parse(alert.resolvedAt) - Date.parse(alert.openedAt)) / 1000)) : "—"}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}
