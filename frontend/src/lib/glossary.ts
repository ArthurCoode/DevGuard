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
};

export const TERMS = {
  operations: {
    label: "Operações",
    technical: null,
    short: "Cada venda, pedido ou cadastro que passou pelo seu sistema, com tudo o que aconteceu com ele.",
  },
  incidents: {
    label: "Problemas",
    technical: "Incidentes",
    short: "Quando algo grave acontece, a DevGuard junta os sinais num problema só e sugere a causa provável.",
  },
  alerts: {
    label: "Alertas",
    technical: null,
    short: "Avisos automáticos quando algo foge do normal: falhas em série, nada chegando, pedidos parados.",
  },
  sequences: {
    label: "Fluxos esperados",
    technical: "Sequências",
    short: "A ordem que as etapas devem seguir (ex.: pedido criado → pagamento aprovado em até 5 min).",
  },
  integrity: {
    label: "Conferência de dados",
    technical: "Integridade de dados",
    short: "Compara dois sistemas (ex.: loja e ERP) e mostra onde os dados não batem.",
  },
  divergences: {
    label: "Dados que não batem",
    technical: "Divergências",
    short: "Registros que estão diferentes, faltando ou repetidos entre os dois sistemas comparados.",
  },
  rules: {
    label: "Regras de conferência",
    technical: "Regras de integridade",
    short: "O que comparar, de onde, e de quanto em quanto tempo.",
  },
  sources: {
    label: "Conexões",
    technical: "Fontes de dados",
    short: "De onde a DevGuard lê os dados para comparar: um banco de dados ou uma planilha (CSV).",
  },
  settings: {
    label: "Configurações",
    technical: null,
    short: "Chaves de integração e ajustes do projeto.",
  },
  apiKeys: {
    label: "Chaves de integração",
    technical: "Chaves de API",
    short: "A senha que o seu sistema usa para enviar informações à DevGuard.",
  },
} satisfies Record<string, Term>;

export type TermKey = keyof typeof TERMS;

/** Texto da dica ao passar o mouse: "Termo técnico: Incidentes". */
export function technicalHint(key: TermKey): string | undefined {
  const term: Term = TERMS[key];
  return term.technical ? `Termo técnico: ${term.technical}` : undefined;
}
