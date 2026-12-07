import type { Confidence, IncidentStatus, SignalKind } from "./types";

/** Rótulos de incidentes, usados por Server e Client Components (arquivo neutro, como lib/integrity.ts). */

export const INCIDENT_STATUS: Record<IncidentStatus, { label: string; tone: "bad" | "warn" | "info" | "ok"; help: string }> = {
  OPEN: { label: "Aberto", tone: "bad", help: "Ninguém assumiu ainda." },
  INVESTIGATING: { label: "Investigando", tone: "warn", help: "Alguém está procurando a causa." },
  MITIGATED: { label: "Mitigado", tone: "info", help: "O impacto parou, mas a causa ainda não foi corrigida." },
  RESOLVED: { label: "Resolvido", tone: "ok", help: "Causa entendida e corrigida (com causa raiz registrada)." },
};

/** Ordem do ciclo de vida, para o select de status. */
export const INCIDENT_STATUSES: IncidentStatus[] = ["OPEN", "INVESTIGATING", "MITIGATED", "RESOLVED"];

/** Mesmo limite do backend (IncidentWorkflow.MIN_TEXT). */
export const MIN_RESOLUTION_TEXT = 10;

export const CONFIDENCE: Record<Confidence, { label: string; tone: "bad" | "warn" | "neutral" }> = {
  HIGH: { label: "Confiança alta", tone: "bad" },
  MEDIUM: { label: "Confiança média", tone: "warn" },
  LOW: { label: "Confiança baixa", tone: "neutral" },
};

export const SIGNAL_KIND: Record<SignalKind, string> = {
  ALERT: "Alerta de eventos",
  DIVERGENCES: "Divergências de dados",
  INTEGRITY_RUN_FAILED: "Verificação de integridade falhou",
};

export const INCIDENT_EVENT: Record<string, string> = {
  OPENED: "abriu o incidente",
  SIGNAL_ATTACHED: "anexou um sinal novo",
  SEVERITY_RAISED: "elevou a gravidade",
  STATUS_CHANGED: "mudou o status",
  ASSIGNED: "atribuiu a",
  UNASSIGNED: "removeu o responsável",
  SEVERITY_CHANGED: "ajustou a gravidade",
  COMMENTED: "comentou",
};

/** 4,5 min / 2 h 10 min / 1 d 3 h — tempos de resposta legíveis. */
export function formatMinutes(minutes: number | null): string {
  if (minutes === null) return "—";
  if (minutes < 60) return `${minutes.toLocaleString("pt-BR", { maximumFractionDigits: 1 })} min`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) {
    const rest = Math.round(minutes % 60);
    return rest ? `${hours} h ${rest} min` : `${hours} h`;
  }
  const days = Math.floor(hours / 24);
  const restHours = hours % 24;
  return restHours ? `${days} d ${restHours} h` : `${days} d`;
}
