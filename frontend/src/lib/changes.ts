import type { PullRequestState, RiskLevel } from "./types";

/** Mesma escala de cores da gravidade: baixo = neutro, médio = amarelo, alto/crítico = vermelho. */
export const RISK: Record<RiskLevel, { label: string; tone: "neutral" | "warn" | "bad"; help: string }> = {
  LOW: { label: "Risco baixo", tone: "neutral", help: "Mudança pequena ou contida." },
  MEDIUM: { label: "Risco médio", tone: "warn", help: "Vale uma revisão com atenção." },
  HIGH: { label: "Risco alto", tone: "bad", help: "Revise com calma e acompanhe depois do deploy." },
  CRITICAL: { label: "Risco crítico", tone: "bad", help: "Considere dividir, testar mais ou publicar com rollback pronto." },
};

export const PR_STATE: Record<PullRequestState, { label: string; tone: "info" | "ok" | "neutral" }> = {
  OPEN: { label: "Aberto", tone: "info" },
  MERGED: { label: "Integrado", tone: "ok" },
  CLOSED: { label: "Fechado", tone: "neutral" },
};

/** Última entrega do webhook, em português. */
export function deliveryLabel(status: string | null): string {
  if (!status) return "nenhuma entrega ainda";
  if (status === "ping") return "teste do GitHub recebido";
  if (status === "ignored") return "evento ignorado (não é de PR)";
  if (status === "other_repository") return "PR de outro repositório (ignorado)";
  if (status.startsWith("pull_request.")) return `PR ${status.slice("pull_request.".length)}`;
  return status;
}

export function formatLeadTime(minutes: number): string {
  if (minutes < 1) return "menos de 1 min antes";
  if (minutes < 120) return `${minutes} min antes`;
  const hours = Math.floor(minutes / 60);
  return `${hours} h antes`;
}
