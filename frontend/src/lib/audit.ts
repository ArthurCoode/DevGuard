import { ROLE_LABEL } from "./format";
import { INCIDENT_STATUS } from "./incidents";
import { DIVERGENCE_STATUS, SEVERITY } from "./integrity";
import type { AuditLog, DivergenceStatus, IncidentStatus, Severity } from "./types";

/**
 * O backend guarda o fato (código + dados); a frase é decisão de tela. Se o backend gravasse a frase pronta,
 * trocar um texto exigiria reescrever o histórico. Ação fora do mapa mostra o código: nunca some.
 */

export type Sentence = {
  verb: string;
  target?: string | null;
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
    // Sem autor de propósito: a pessoa pediu para apagar os dados dela (LGPD).
    account_deleted: () => ({ verb: "registrou a exclusão de uma conta, a pedido da própria pessoa (nome e IP removidos)" }),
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
    // Revogação não guarda o nome, só o prefixo da chave.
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

ACTIONS.github_integration = {
  created: (log) => ({
    verb: "conectou o GitHub ao projeto",
    target: log.targetLabel,
    extra: text(log.details.repository) ? `(${text(log.details.repository)})` : null,
  }),
  updated: (log) => ({
    verb: "alterou a integração com o GitHub do projeto",
    target: log.targetLabel,
    extra: log.details.accessTokenChanged ? "(token trocado)" : null,
  }),
  secret_rotated: (log) => ({ verb: "gerou um novo segredo do webhook do GitHub no projeto", target: log.targetLabel }),
  deleted: (log) => ({ verb: "desconectou o GitHub do projeto", target: log.targetLabel }),
};

export function describe(log: AuditLog): Sentence {
  const [category, ...rest] = log.action.split(".");
  const describer = ACTIONS[category]?.[rest.join(".")];
  return describer ? describer(log) : { verb: `fez a ação “${log.action}”`, target: log.targetLabel };
}

export const AUDIT_GROUPS = [
  { key: "", label: "Tudo", categories: [] },
  { key: "team", label: "Equipe", categories: ["member", "invitation", "user"] },
  { key: "projects", label: "Projetos", categories: ["project", "environment"] },
  { key: "keys", label: "Chaves de integração", categories: ["api_key"] },
  { key: "incidents", label: "Problemas", categories: ["incident"] },
  { key: "integrity", label: "Conferência de dados", categories: ["data_source", "integrity_rule", "divergence"] },
  { key: "monitoring", label: "Alertas e fluxos", categories: ["alert_rule", "sequence"] },
  { key: "changes", label: "Mudanças", categories: ["github_integration"] },
] as const;

export type AuditGroupKey = (typeof AUDIT_GROUPS)[number]["key"];

