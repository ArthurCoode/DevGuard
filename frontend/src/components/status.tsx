import { CONFIDENCE, INCIDENT_STATUS } from "@/lib/incidents";
import { DIVERGENCE_STATUS, SEVERITY } from "@/lib/integrity";
import type {
  Confidence,
  DivergenceStatus,
  IncidentStatus,
  OperationStatus,
  RunStatus,
  SequenceStatus,
  SequenceStepState,
  Severity,
  SourceStatus,
} from "@/lib/types";
import { cn } from "./ui";

/**
 * Cores com significado fixo em todo o app:
 *   verde = ok · vermelho = falha/parada · amarelo = atrasada · azul = em andamento.
 * (O laranja é a cor da MARCA e de ação; nunca é usado como "status".)
 * Sempre com TEXTO junto: cor sozinha não serve para quem é daltônico.
 */

const SEQUENCE: Record<SequenceStatus, { label: string; tone: Tone }> = {
  IN_PROGRESS: { label: "Em andamento", tone: "info" },
  COMPLETED: { label: "Concluída", tone: "ok" },
  COMPLETED_LATE: { label: "Concluída com atraso", tone: "warn" },
  STALLED: { label: "Parada", tone: "bad" },
};

const STEP: Record<SequenceStepState, { label: string; tone: Tone }> = {
  DONE: { label: "No prazo", tone: "ok" },
  DONE_LATE: { label: "Atrasada", tone: "warn" },
  PENDING: { label: "Aguardando", tone: "info" },
  MISSING: { label: "Não chegou", tone: "bad" },
};

type Tone = "ok" | "bad" | "warn" | "info" | "neutral";

export const TONE_TEXT: Record<Tone, string> = {
  ok: "text-success",
  bad: "text-danger",
  warn: "text-warning",
  info: "text-info",
  neutral: "text-muted",
};

export function Pill({ tone, children }: { tone: Tone; children: React.ReactNode }) {
  return (
    <span
      className={cn(
        "inline-flex items-center gap-1.5 whitespace-nowrap rounded-full px-2.5 py-0.5 text-xs font-semibold",
        tone === "ok" && "bg-success/12 text-success",
        tone === "bad" && "bg-danger/12 text-danger",
        tone === "warn" && "bg-warning/12 text-warning",
        tone === "info" && "bg-info/12 text-info",
        tone === "neutral" && "bg-surface-2 text-muted",
      )}
    >
      <span className="h-1.5 w-1.5 rounded-full bg-current" aria-hidden="true" />
      {children}
    </span>
  );
}

export function OperationStatusPill({ status, failureCount }: { status: OperationStatus; failureCount: number }) {
  return status === "FAILED" ? (
    <Pill tone="bad">
      {failureCount} {failureCount === 1 ? "falha" : "falhas"}
    </Pill>
  ) : (
    <Pill tone="ok">Sem falhas</Pill>
  );
}

export function SequenceStatusPill({ status }: { status: SequenceStatus | null }) {
  if (!status) return <span className="text-xs text-faint">Sem sequência</span>;
  const { label, tone } = SEQUENCE[status];
  return <Pill tone={tone}>{label}</Pill>;
}

export function stepStateInfo(state: SequenceStepState) {
  return STEP[state];
}

// ------------------------------------------------------------------ integridade de dados

export function DivergenceStatusPill({ status }: { status: DivergenceStatus }) {
  const { label, tone } = DIVERGENCE_STATUS[status];
  return <Pill tone={tone}>{label}</Pill>;
}

export function SeverityPill({ severity }: { severity: Severity }) {
  const { label, tone } = SEVERITY[severity];
  return <Pill tone={tone}>{label}</Pill>;
}

const RUN: Record<RunStatus, { label: string; tone: Tone }> = {
  RUNNING: { label: "Executando", tone: "info" },
  SUCCEEDED: { label: "Concluída", tone: "ok" },
  FAILED: { label: "Falhou", tone: "bad" },
};

export function RunStatusPill({ status }: { status: RunStatus }) {
  const { label, tone } = RUN[status];
  return <Pill tone={tone}>{label}</Pill>;
}

const SOURCE: Record<SourceStatus, { label: string; tone: Tone }> = {
  UNTESTED: { label: "Não testada", tone: "neutral" },
  CONNECTED: { label: "Conectada", tone: "ok" },
  FAILED: { label: "Falha na conexão", tone: "bad" },
  READY: { label: "Pronta", tone: "ok" },
};

export function SourceStatusPill({ status }: { status: SourceStatus }) {
  const { label, tone } = SOURCE[status];
  return <Pill tone={tone}>{label}</Pill>;
}

// ------------------------------------------------------------------ incidentes

export function IncidentStatusPill({ status }: { status: IncidentStatus }) {
  const { label, tone } = INCIDENT_STATUS[status];
  return <Pill tone={tone}>{label}</Pill>;
}

export function ConfidencePill({ confidence }: { confidence: Confidence }) {
  const { label, tone } = CONFIDENCE[confidence];
  return <Pill tone={tone}>{label}</Pill>;
}
