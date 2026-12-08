import "server-only";

import { api } from "./api";
import { getApiKeys, getAlertRules, getDataSources, getIntegrityRules, getInvitations, getMembers, getSequences } from "./data";
import type { OperationSummary, Page } from "./types";

/**
 * CHECKLIST DE PRIMEIROS PASSOS.
 *
 * De onde vem o "feito"? Do PRÓPRIO ESTADO do projeto, não de cliques
 * marcados. Se existe uma chave de integração, o passo "criar chave" está
 * feito, não importa por onde a pessoa criou. Vantagens:
 *   - nunca mente (não dá para marcar sem fazer, nem esquecer de marcar);
 *   - não precisa de tabela nova no banco: tudo já existe nos endpoints.
 *
 * Custo: 8 leituras em paralelo (Promise.allSettled). Para um MVP é ok,
 * porque o layout do projeto não é refeito a cada troca de aba. Se pesar,
 * o próximo passo é um endpoint único no backend (GET .../onboarding) que
 * responde tudo com um SELECT de vários EXISTS(...) — uma ida ao banco.
 */

export type OnboardingStep = {
  id: string;
  title: string;
  description: string;
  href: string;
  action: string;
  done: boolean;
  optional?: boolean;
};

/** Só sabemos se existe pelo menos uma operação: basta pedir 1 item. */
async function hasOperations(organizationId: string, projectId: string): Promise<boolean> {
  const page = await api<Page<OperationSummary>>(
    `/api/organizations/${organizationId}/projects/${projectId}/operations?limit=1`,
  );
  return page.items.length > 0;
}

/**
 * allSettled e não all: se UMA leitura falhar (API lenta, permissão), o
 * passo aparece como "não feito" e o resto do checklist continua de pé.
 * Um guia de ajuda nunca deve derrubar a página.
 */
function settled<T>(result: PromiseSettledResult<T>, fallback: T): T {
  return result.status === "fulfilled" ? result.value : fallback;
}

export async function getOnboarding(organizationId: string, projectId: string): Promise<OnboardingStep[]> {
  const [keys, operations, sequences, sources, rules, alertRules, members, invitations] = await Promise.allSettled([
    getApiKeys(organizationId, projectId),
    hasOperations(organizationId, projectId),
    getSequences(organizationId, projectId),
    getDataSources(organizationId, projectId),
    getIntegrityRules(organizationId, projectId),
    getAlertRules(organizationId, projectId),
    getMembers(organizationId),
    getInvitations(organizationId),
  ]);
  const base = `/o/${organizationId}/projects/${projectId}`;

  return [
    {
      id: "project",
      title: "Criar o projeto",
      description: "Feito! O projeto é o sistema que a DevGuard vai acompanhar.",
      href: base,
      action: "Ver",
      done: true,
    },
    {
      id: "api-key",
      title: "Criar uma chave de integração",
      description: "É a senha que o seu sistema usa para mandar informações para a DevGuard.",
      href: `${base}/settings`,
      action: "Criar chave",
      done: settled(keys, []).some((key) => !key.revokedAt),
    },
    {
      id: "first-event",
      title: "Receber a primeira informação do seu sistema",
      description: "Entregue a chave para quem programa o seu sistema. Quando a primeira venda ou pedido chegar, este passo se marca sozinho.",
      href: `${base}/settings`,
      action: "Ver como enviar",
      done: settled(operations, false),
    },
    {
      id: "alert-rule",
      title: "Criar uma regra de alerta",
      description: "Para ser avisado quando algo sair do normal, como várias falhas seguidas.",
      href: `${base}/alerts`,
      action: "Criar alerta",
      done: settled(alertRules, []).length > 0,
    },
    {
      // Passo da EMPRESA (não do projeto): feito em qualquer projeto, vale para todos.
      id: "team",
      title: "Convidar a equipe",
      description: "Chame quem também precisa acompanhar o sistema. Basta o e-mail da pessoa.",
      href: `/o/${organizationId}/team`,
      action: "Convidar",
      // Feito se já tem mais alguém OU um convite esperando resposta.
      done: settled(members, []).length > 1 || settled(invitations, []).length > 0,
    },
    {
      id: "sequence",
      title: "Desenhar um fluxo esperado",
      description: "Diga em que ordem as etapas devem acontecer, para a DevGuard notar quando uma não chega.",
      href: `${base}/sequences/new`,
      action: "Criar fluxo",
      done: settled(sequences, []).length > 0,
      optional: true,
    },
    {
      id: "source",
      title: "Cadastrar uma conexão",
      description: "Um banco de dados ou planilha que a DevGuard pode ler para conferir os dados.",
      href: `${base}/integrity/sources`,
      action: "Cadastrar",
      done: settled(sources, []).length > 0,
      optional: true,
    },
    {
      id: "integrity-rule",
      title: "Criar uma regra de conferência",
      description: "Compare dois sistemas (ex.: loja e ERP) e veja o que não bate.",
      href: `${base}/integrity/rules/new`,
      action: "Criar regra",
      done: settled(rules, []).length > 0,
      optional: true,
    },
  ];
}
