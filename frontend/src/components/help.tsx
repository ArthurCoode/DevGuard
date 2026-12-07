"use client";

import { usePathname } from "next/navigation";
import { HelpCircle, Lightbulb, X } from "lucide-react";
import { TERMS, type Term, type TermKey } from "@/lib/glossary";
import { useLocalFlag } from "@/lib/use-local-flag";

/**
 * AJUDA EM CADA TELA: a caixa "O que é isto?" no topo de cada aba.
 *
 * Por que uma caixa que se esconde (e não um tutorial em vídeo ou um
 * "tour" com setas)? A pessoa lê no lugar e na hora em que precisa, e quem
 * já entendeu fecha com um clique. Fechada, ela vira um botão discreto
 * "O que é isto?" para reabrir — a ajuda nunca some de vez.
 *
 * "Já fechei" fica no navegador (useLocalFlag), por tela.
 */

const STORAGE_KEY = "devguard:help-hidden";

/** Qual termo do glossário explica cada tela (caminho depois de /projects/[id]). */
const HELP_BY_PATH: Array<[RegExp, TermKey]> = [
  [/^$/, "operations"],
  [/^\/incidents$/, "incidents"],
  [/^\/alerts$/, "alerts"],
  [/^\/sequences$/, "sequences"],
  [/^\/integrity$/, "integrity"],
  [/^\/integrity\/rules$/, "rules"],
  [/^\/integrity\/sources$/, "sources"],
  [/^\/settings$/, "settings"],
];

const PROJECT_PATH = /^\/o\/[^/]+\/projects\/[^/]+(.*)$/;

/** Ajuda da tela atual, escolhida pelo endereço. Fica no layout do projeto. */
export function PageHelp() {
  const pathname = usePathname();
  const rest = PROJECT_PATH.exec(pathname)?.[1];
  const key = rest === undefined ? undefined : HELP_BY_PATH.find(([re]) => re.test(rest))?.[1];
  // key={key}: ao trocar de aba, é outra caixa (outro estado), não a mesma reaproveitada.
  return key ? <HelpBox key={key} termKey={key} /> : null;
}

export function HelpBox({ termKey }: { termKey: TermKey }) {
  const [hidden, setHidden] = useLocalFlag(STORAGE_KEY, termKey);
  if (hidden === null) return null;

  const term: Term = TERMS[termKey];

  if (hidden) {
    return (
      <div className="-mb-3 flex justify-end">
        <button
          type="button"
          onClick={() => setHidden(false)}
          className="inline-flex items-center gap-1.5 rounded-lg px-2 py-1 text-sm text-muted hover:bg-surface-2 hover:text-ink"
        >
          <HelpCircle className="h-4 w-4" /> O que é isto?
        </button>
      </div>
    );
  }

  return (
    <section
      aria-label={`Ajuda: ${term.label}`}
      // Azul (info) e não laranja: laranja é só para ações. Ajuda é informação.
      className="rounded-xl border border-info/30 bg-info/8 p-4 sm:p-5"
    >
      <div className="flex items-start gap-3">
        <Lightbulb className="mt-0.5 h-5 w-5 shrink-0 text-info" aria-hidden="true" />
        <div className="min-w-0 flex-1">
          <h2 className="text-base font-semibold">{term.label}: o que é e como usar</h2>
          <p className="mt-1 text-[15px] text-ink">{term.short}</p>
          <p className="mt-3 text-sm font-semibold text-ink-strong">Como usar</p>
          <ol className="mt-1.5 flex flex-col gap-1.5">
            {term.steps.map((step, i) => (
              <li key={i} className="flex gap-2.5 text-[15px] text-ink">
                <span
                  aria-hidden="true"
                  className="mt-0.5 flex h-5 w-5 shrink-0 items-center justify-center rounded-full bg-info/20 text-xs font-semibold text-info"
                >
                  {i + 1}
                </span>
                {step}
              </li>
            ))}
          </ol>
          {term.technical ? (
            <p className="mt-3 text-xs text-faint">Nome técnico: {term.technical}</p>
          ) : null}
        </div>
        <button
          type="button"
          onClick={() => setHidden(true)}
          className="inline-flex shrink-0 items-center gap-1 rounded-lg px-2 py-1 text-sm text-muted hover:bg-surface-2 hover:text-ink"
        >
          <X className="h-4 w-4" aria-hidden="true" /> Entendi, esconder
        </button>
      </div>
    </section>
  );
}
