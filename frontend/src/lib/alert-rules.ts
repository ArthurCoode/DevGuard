import type { AlertRuleType } from "./types";

/**
 * Rótulos dos tipos de regra. Fica num arquivo "neutro" (nem servidor nem
 * cliente) porque os dois lados usam. Um objeto exportado de um arquivo
 * "use client" NÃO chega como objeto num Server Component — chega como uma
 * referência para o navegador. Constantes compartilhadas moram em lib/.
 */
export const RULE_TYPES: Record<AlertRuleType, { label: string; help: string }> = {
  OPERATIONS_STALLED: { label: "Operações paradas", help: "Dispara quando N ou mais operações ficam paradas na janela." },
  FAILURE_SPIKE: { label: "Pico de falhas", help: "Dispara com N ou mais eventos com falha na janela." },
  REJECTED_EVENTS: { label: "Eventos rejeitados", help: "Dispara com N ou mais eventos inválidos na janela." },
  NO_EVENTS: { label: "Nenhum evento", help: "Dispara se nenhum evento chegar durante a janela inteira." },
};
