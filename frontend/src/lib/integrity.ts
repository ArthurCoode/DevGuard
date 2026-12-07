import type { ComparisonType, DivergenceStatus, DivergenceType, Severity, Transform } from "./types";

/**
 * Rótulos da integridade de dados, usados por Server e Client Components
 * (por isso num arquivo neutro em lib/, como o alert-rules.ts).
 */

export const DIVERGENCE_TYPE: Record<DivergenceType, { label: string; short: string }> = {
  MISSING_IN_RIGHT: { label: "Ausente na fonte B", short: "Ausente em B" },
  MISSING_IN_LEFT: { label: "Ausente na fonte A", short: "Ausente em A" },
  DUPLICATE: { label: "Registro duplicado", short: "Duplicado" },
  VALUE_MISMATCH: { label: "Valor diferente", short: "Valor" },
  STATUS_MISMATCH: { label: "Status diferente", short: "Status" },
  TIME_MISMATCH: { label: "Data/hora diferente", short: "Data" },
};

export const DIVERGENCE_STATUS: Record<DivergenceStatus, { label: string; tone: "info" | "warn" | "neutral" | "ok" }> = {
  NEW: { label: "Nova", tone: "info" },
  INVESTIGATING: { label: "Em investigação", tone: "warn" },
  ACKNOWLEDGED: { label: "Reconhecida", tone: "neutral" },
  RESOLVED: { label: "Resolvida", tone: "ok" },
  IGNORED: { label: "Ignorada", tone: "neutral" },
};

/** Ordem de exibição nos selects: do mais grave ao menos. */
export const SEVERITIES: Severity[] = ["CRITICAL", "HIGH", "MEDIUM", "LOW"];

export const SEVERITY: Record<Severity, { label: string; tone: "bad" | "warn" | "neutral" }> = {
  CRITICAL: { label: "Crítica", tone: "bad" },
  HIGH: { label: "Alta", tone: "bad" },
  MEDIUM: { label: "Média", tone: "warn" },
  LOW: { label: "Baixa", tone: "neutral" },
};

/** Fechar exige justificativa (mesma regra do backend: DivergenceWorkflow). */
export const CLOSED_STATUSES: DivergenceStatus[] = ["RESOLVED", "IGNORED"];
export const MIN_JUSTIFICATION = 10;

export const COMPARISON_TYPE: Record<ComparisonType, { label: string; help: string }> = {
  TEXT: { label: "Texto", help: "Iguais depois da transformação escolhida." },
  NUMBER: { label: "Número", help: "Entende 1.234,56 e 1234.56. Aceita tolerância (ex.: 0,01)." },
  DATE: { label: "Data/hora", help: "Entende ISO, dd/mm/aaaa e datas sem fuso (usa o fuso da regra)." },
  STATUS: { label: "Status", help: "Usa o mapa de equivalência: paid=PAGO, pending=PENDENTE." },
};

export const TRANSFORM: Record<Transform, string> = {
  NONE: "Sem transformação",
  LOWERCASE: "minúsculas",
  UPPERCASE: "MAIÚSCULAS",
  DIGITS_ONLY: "Só dígitos (CPF, telefone)",
};

/** Ações do histórico, em frase. */
export const EVENT_LABEL: Record<string, string> = {
  DETECTED: "detectou a divergência",
  CLEARED: "não encontrou mais na última execução",
  REAPPEARED: "encontrou de novo",
  STATUS_CHANGED: "mudou o status",
  ASSIGNED: "atribuiu a",
  UNASSIGNED: "removeu o responsável",
  SEVERITY_CHANGED: "mudou a gravidade",
  COMMENTED: "comentou",
};

/** Frequências oferecidas no formulário (a API aceita 5 a 10080 minutos). */
export const FREQUENCIES = [
  { minutes: 5, label: "A cada 5 min" },
  { minutes: 15, label: "A cada 15 min" },
  { minutes: 60, label: "De hora em hora" },
  { minutes: 360, label: "A cada 6 h" },
  { minutes: 1440, label: "Uma vez por dia" },
  { minutes: 10080, label: "Uma vez por semana" },
] as const;

export function frequencyLabel(minutes: number): string {
  return FREQUENCIES.find((f) => f.minutes === minutes)?.label ?? `A cada ${minutes} min`;
}

/** "HIGH → CRITICAL" (como a API grava no histórico) -> "Alta → Crítica" (como a tela mostra). */
export function severityChangeLabel(note: string | null): string {
  if (!note) return "";
  return note.replace(/\b(LOW|MEDIUM|HIGH|CRITICAL)\b/g, (code) => SEVERITY[code as keyof typeof SEVERITY].label);
}
