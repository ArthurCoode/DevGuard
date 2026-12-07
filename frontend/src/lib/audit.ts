import { ROLE_LABEL } from "./format";
import { INCIDENT_STATUS } from "./incidents";
import { DIVERGENCE_STATUS, SEVERITY } from "./integrity";
import type { AuditLog, DivergenceStatus, IncidentStatus, Severity } from "./types";

/**
 * TRADUTOR DO HISTÓRICO: transforma "member.role_changed {from: VIEWER, to: ADMIN}"
 * em "mudou o papel de Maria, de Leitor para Admin".
 *
 * Por que no frontend e não no backend? O backend guarda o FATO (código da
 * ação + dados). Como mostrar é decisão de tela: o mesmo fato pode virar uma
 * frase aqui, uma linha num CSV ou um evento num SIEM. Se o backend gravasse a
 * frase pronta, trocar um texto exigiria reescrever o histórico — e histórico
 * de auditoria não se reescreve.
 *
 * Ação nova que ainda não está no mapa? Cai no "fallback": mostra o código.
 * Feio, mas nunca esconde que algo aconteceu.
 */

export type Sentence = {
  /** "criou o projeto" */
  verb: string;
  /** "Loja virtual" — aparece entre aspas, em destaque */
  target?: string | null;
  /** "de Leitor para Admin" */
  extra?: string | null;
};

type Describe = (log: AuditLog) => Sentence;

const text = (value: unknown): string | null => (typeof value === "string" && value ? value : null);

function fromTo(log: AuditLog, labels: Record<string, string>): string | null {
  const from = text(log.details.from);
  const to = text(log.details.to);
  if (!from || !to) return null;
  return `de ${labels[from] ?? from} para ${labels[to] ?? to}`;
}

const roles: Record<string, string> = ROLE_LABEL;
const severities = Object.fromEntries(Object.entries(SEVERITY).map(([k, v]) => [k, v.label])) as Record<Severity, string>;
const divergenceStatuses = Object.fromEntries(
  Object.entries(DIVERGENCE_STATUS).map(([k, v]) => [k, v.label]),
) as Record<DivergenceStatus, string>;
const incidentStatuses = Object.fromEntries(
  Object.entries(INCIDENT_STATUS).map(([k, v]) => [k, v.label]),
) as Record<IncidentStatus, string>;

/** "criou/alterou/excluiu" para as ações de CRUD comuns. */
function crud(noun: string): Record<string, Describe> {
  return {
    created: (log) => ({ verb: `criou ${noun}`, target: log.targetLabel }),
    updated: (log) => ({ verb: `alterou ${noun}`, target: log.targetLabel }),
    deleted: (log) => ({ verb: `excluiu ${noun}`, target: log.targetLabel }),
  };
}

const ACTIONS: Record<string, Record<string, Describe>> = {
  user: {
    registered: () => ({ verb: "criou a conta e a empresa" }),
  },
  project: {
    ...crud("o projeto"),
    updated: (log) => {
      const name = log.details.name as { from?: string; to?: string } | undefined;
      return {
        verb: "alterou o projeto",
        target: log.targetLabel,
        extra: name?.from && name?.to ? `(nome: “${name.from}” → “${name.to}”)` : null,
      };
    },
  },
  environment: crud("o ambiente"),
  api_key: {
    created: (log) => ({ verb: "criou a chave de integração", target: log.targetLabel }),
    // Revogação não guarda o nome, só o começo da chave (prefixo).
    revoked: (log) => ({ verb: "revogou a chave de integração", target: log.targetLabel ?? text(log.details.prefix) }),
  },
  sequence: crud("o fluxo esperado"),
  alert_rule: crud("a regra de alerta"),
  data_source: {
    ...crud("a conexão"),
    updated: (log) => ({
      verb: "alterou a conexão",
      target: log.targetLabel,
      extra: log.details.passwordChanged === true ? "(trocou a senha)" : null,
    }),
    tested: (log) => ({
      verb: "testou a conexão",
      target: log.targetLabel,
      extra: log.details.ok === true ? "(funcionou)" : "(falhou)",
    }),
  },
  integrity_rule: {
    ...crud("a regra de conferência"),
    run_requested: (log) => ({ verb: "mandou rodar agora a regra de conferência", target: log.targetLabel }),
  },
  divergence: {
    status_changed: (log) => ({
      verb: "mudou a situação do registro que não bate",
      target: log.targetLabel,
      extra: fromTo(log, divergenceStatuses),
    }),
    assigned: (log) => ({ verb: "mudou o responsável pelo registro que não bate", target: log.targetLabel }),
    severity_changed: (log) => ({
      verb: "mudou a gravidade do registro que não bate",
      target: log.targetLabel,
      extra: fromTo(log, severities),
    }),
  },
  incident: {
    status_changed: (log) => ({
      verb: "mudou a situação do problema",
      target: log.targetLabel,
      extra: fromTo(log, incidentStatuses),
    }),
    assigned: (log) => ({ verb: "mudou o responsável pelo problema", target: log.targetLabel }),
    severity_changed: (log) => ({
      verb: "mudou a gravidade do problema",
      target: log.targetLabel,
      extra: fromTo(log, severities),
    }),
  },
  member: {
    role_changed: (log) => ({ verb: "mudou o papel de", target: log.targetLabel, extra: fromTo(log, roles) }),
    removed: (log) => ({ verb: "removeu", target: log.targetLabel, extra: "da empresa" }),
    left: () => ({ verb: "saiu da empresa" }),
  },
  invitation: {
    created: (log) => ({
      verb: "convidou",
      target: text(log.details.email),
      extra: text(log.details.role) ? `como ${roles[text(log.details.role)!] ?? log.details.role}` : null,
    }),
    revoked: (log) => ({ verb: "cancelou o convite de", target: text(log.details.email) }),
    accepted: (log) => ({
      verb: "aceitou o convite e entrou na empresa",
      extra: text(log.details.role) ? `como ${roles[text(log.details.role)!] ?? log.details.role}` : null,
    }),
  },
};

export function describe(log: AuditLog): Sentence {
  const [category, ...rest] = log.action.split(".");
  const describer = ACTIONS[category]?.[rest.join(".")];
  return describer ? describer(log) : { verb: `fez a ação “${log.action}”`, target: log.targetLabel };
}

/**
 * Filtros da tela: grupos com nome de gente, não de tabela. Cada grupo vira
 * uma lista de categorias do backend (?category=member,invitation,user).
 */
export const AUDIT_GROUPS = [
  { key: "", label: "Tudo", categories: [] },
  { key: "team", label: "Equipe", categories: ["member", "invitation", "user"] },
  { key: "projects", label: "Projetos", categories: ["project", "environment"] },
  { key: "keys", label: "Chaves de integração", categories: ["api_key"] },
  { key: "incidents", label: "Problemas", categories: ["incident"] },
  { key: "integrity", label: "Conferência de dados", categories: ["data_source", "integrity_rule", "divergence"] },
  { key: "monitoring", label: "Alertas e fluxos", categories: ["alert_rule", "sequence"] },
] as const;

export type AuditGroupKey = (typeof AUDIT_GROUPS)[number]["key"];

