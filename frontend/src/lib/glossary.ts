/**
 * GLOSSÁRIO: o nome que a PESSOA vê x o termo técnico.
 *
 * Por que um arquivo só? Abas, títulos, dicas e ajuda usam os mesmos nomes.
 * Espalhados pelo código, eles divergem ("Divergências" aqui, "Diferenças"
 * ali) e a pessoa se perde. Centralizado, mudar um nome é mudar uma linha.
 *
 * Regra de escrita: o NOME diz o que a pessoa ganha olhando a tela, em
 * palavras do dia a dia. O termo técnico continua visível na dica (title)
 * e na ajuda, porque quem é da área (e a documentação) usa esse termo.
 */
export type Term = {
  /** Nome exibido em abas, menus e títulos. */
  label: string;
  /** Termo técnico equivalente (aparece como dica). null quando o nome já é o termo. */
  technical: string | null;
  /** Uma frase: o que é isto, em linguagem simples. */
  short: string;
  /**
   * "Como usar": 2 a 4 passos curtos, cada um começando por um verbo.
   * Passo numerado é mais fácil de seguir do que um parágrafo — a pessoa
   * sabe onde está e o que vem depois.
   */
  steps: string[];
};

export const TERMS = {
  operations: {
    label: "Operações",
    technical: null,
    short: "Cada venda, pedido ou cadastro que passou pelo seu sistema, com tudo o que aconteceu com ele.",
    steps: [
      "Envie eventos do seu sistema usando uma chave de integração (em Configurações).",
      "Cada venda ou pedido vira uma linha aqui, com a situação dele.",
      "Clique numa linha para ver, passo a passo, tudo o que aconteceu.",
    ],
  },
  incidents: {
    label: "Problemas",
    technical: "Incidentes",
    short: "Quando algo grave acontece, a DevGuard junta os sinais num problema só e sugere a causa provável.",
    steps: [
      "Você não precisa criar nada: os problemas abrem sozinhos quando algo grave acontece.",
      "Abra o problema para ver os sinais, a causa provável e o que conferir primeiro.",
      "Marque quem está cuidando e, quando resolver, escreva o que foi feito.",
    ],
  },
  alerts: {
    label: "Alertas",
    technical: null,
    short: "Avisos automáticos quando algo foge do normal: falhas em série, nada chegando, pedidos parados.",
    steps: [
      "Crie uma regra de alerta dizendo o que é “fora do normal” (ex.: 5 falhas em 10 minutos).",
      "Quando a regra disparar, o alerta aparece aqui e pode abrir um problema.",
      "O alerta some sozinho quando a situação volta ao normal.",
    ],
  },
  sequences: {
    label: "Fluxos esperados",
    technical: "Sequências",
    short: "A ordem que as etapas devem seguir (ex.: pedido criado → pagamento aprovado em até 5 min).",
    steps: [
      "Diga qual evento começa o fluxo (ex.: pedido criado).",
      "Liste as etapas que devem vir depois e o prazo de cada uma.",
      "Se uma etapa não chegar no prazo, a operação aparece como parada.",
    ],
  },
  integrity: {
    label: "Conferência de dados",
    technical: "Integridade de dados",
    short: "Compara dois sistemas (ex.: loja e ERP) e mostra onde os dados não batem.",
    steps: [
      "Cadastre as duas conexões que quer comparar (ex.: banco da loja e planilha do ERP).",
      "Crie uma regra de conferência dizendo o que deve bater entre elas.",
      "Rode a regra: o que não bater aparece aqui para você corrigir.",
    ],
  },
  divergences: {
    label: "Dados que não batem",
    technical: "Divergências",
    short: "Registros que estão diferentes, faltando ou repetidos entre os dois sistemas comparados.",
    steps: [
      "Abra o item para ver lado a lado o valor de cada sistema.",
      "Corrija o dado no sistema certo e marque como resolvido.",
      "Se a próxima conferência achar o mesmo erro, ele volta a aparecer.",
    ],
  },
  rules: {
    label: "Regras de conferência",
    technical: "Regras de integridade",
    short: "O que comparar, de onde, e de quanto em quanto tempo.",
    steps: [
      "Escolha as duas conexões (lado A e lado B).",
      "Diga qual campo identifica o mesmo registro nos dois lados (ex.: número do pedido).",
      "Escolha o que comparar (valor, data, situação) e de quanto em quanto tempo rodar.",
    ],
  },
  sources: {
    label: "Conexões",
    technical: "Fontes de dados",
    short: "De onde a DevGuard lê os dados para comparar: um banco de dados ou uma planilha (CSV).",
    steps: [
      "Clique em “Nova conexão” e escolha o tipo: banco de dados ou planilha (CSV).",
      "Preencha os dados de acesso e use “Testar” para ver se a DevGuard consegue ler.",
      "Depois use a conexão numa regra de conferência.",
    ],
  },
  settings: {
    label: "Configurações",
    technical: null,
    short: "Chaves de integração e ajustes do projeto.",
    steps: [
      "Crie uma chave de integração para o seu sistema conseguir enviar eventos.",
      "Copie a chave na hora: por segurança, ela só aparece uma vez.",
      "Se a chave vazar, revogue e crie outra.",
    ],
  },
  apiKeys: {
    label: "Chaves de integração",
    technical: "Chaves de API",
    short: "A senha que o seu sistema usa para enviar informações à DevGuard.",
    steps: [
      "Crie uma chave e dê um nome que lembre onde ela é usada (ex.: “Loja produção”).",
      "Copie a chave na hora: por segurança, ela só aparece uma vez.",
      "Se a chave vazar, revogue e crie outra.",
    ],
  },
  team: {
    label: "Equipe",
    technical: "Membros e convites",
    short: "As pessoas que usam a DevGuard na sua empresa e o que cada uma pode fazer.",
    steps: [
      "Convide alguém pelo e-mail e escolha o papel (Leitor só consulta; Desenvolvedor também mexe nos problemas; Admin configura tudo).",
      "Copie o link do convite e mande para a pessoa (WhatsApp, e-mail…). Ele vale por 7 dias e só funciona para aquele e-mail.",
      "Quando a pessoa aceitar, ela aparece na lista. Dá para mudar o papel ou remover quando precisar.",
    ],
  },
  audit: {
    label: "Histórico de atividades",
    technical: "Auditoria",
    short: "Tudo o que as pessoas fizeram na empresa: quem criou, mudou ou apagou o quê, e quando.",
    steps: [
      "Use os filtros para ver só um assunto (ex.: Equipe) ou só o que uma pessoa fez.",
      "Clique em “Detalhes” numa linha para ver o endereço de onde a ação veio.",
      "Nada aqui pode ser editado ou apagado: é o registro oficial do que aconteceu.",
    ],
  },
} satisfies Record<string, Term>;

export type TermKey = keyof typeof TERMS;

/** Texto da dica ao passar o mouse: "Termo técnico: Incidentes". */
export function technicalHint(key: TermKey): string | undefined {
  const term: Term = TERMS[key];
  return term.technical ? `Termo técnico: ${term.technical}` : undefined;
}
