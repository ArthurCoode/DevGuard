import type { AlertRuleType } from "./types";

/**
 * Num arquivo neutro (nem servidor nem cliente): um objeto exportado de um arquivo "use client" chega
 * num Server Component como referência, não como objeto.
 */
export const RULE_TYPES: Record<AlertRuleType, { label: string; help: string }> = {
  OPERATIONS_STALLED: { label: "Operações paradas", help: "Dispara quando N ou mais operações ficam paradas na janela." },
  FAILURE_SPIKE: { label: "Pico de falhas", help: "Dispara com N ou mais eventos com falha na janela." },
  REJECTED_EVENTS: { label: "Eventos rejeitados", help: "Dispara com N ou mais eventos inválidos na janela." },
  NO_EVENTS: { label: "Nenhum evento", help: "Dispara se nenhum evento chegar durante a janela inteira." },
};
