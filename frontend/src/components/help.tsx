"use client";

import { usePathname } from "next/navigation";
import { useSyncExternalStore } from "react";
import { HelpCircle, Lightbulb, X } from "lucide-react";
import { TERMS, type Term, type TermKey } from "@/lib/glossary";

/**
 * AJUDA EM CADA TELA: a caixa "O que é isto?" no topo de cada aba.
 *
 * Por que uma caixa que se esconde (e não um tutorial em vídeo ou um
 * "tour" com setas)? A pessoa lê no lugar e na hora em que precisa, e quem
 * já entendeu fecha com um clique. Fechada, ela vira um botão discreto
 * "O que é isto?" para reabrir — a ajuda nunca some de vez.
 *
 * Onde fica guardado "já fechei"? No localStorage do navegador, por tela.
 * É uma preferência de conforto, não um dado importante: se a pessoa trocar
 * de computador, ver a ajuda de novo não faz mal nenhum. Por isso não vale
 * criar tabela e endpoint no backend para isso.
 */

const STORAGE_KEY = "devguard:help-hidden";
const CHANGE_EVENT = "devguard:help-change";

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

function readHidden(): string {
  // localStorage pode lançar erro (modo privado, bloqueio de cookies): sem ele,
  // a ajuda simplesmente aparece sempre.
  try {
    return window.localStorage.getItem(STORAGE_KEY) ?? "";
  } catch {
    return "";
  }
}

function setHidden(key: TermKey, hidden: boolean) {
  const keys = new Set(readHidden().split(",").filter(Boolean));
  if (hidden) keys.add(key);
  else keys.delete(key);
  try {
    window.localStorage.setItem(STORAGE_KEY, [...keys].join(","));
  } catch {
    // sem armazenamento: fecha só até recarregar a página
  }
  // O evento "storage" só avisa OUTRAS abas; esta aba precisa do próprio aviso.
  window.dispatchEvent(new Event(CHANGE_EVENT));
}

function subscribe(onChange: () => void) {
  window.addEventListener("storage", onChange);
  window.addEventListener(CHANGE_EVENT, onChange);
  return () => {
    window.removeEventListener("storage", onChange);
    window.removeEventListener(CHANGE_EVENT, onChange);
  };
}

/**
 * useSyncExternalStore: o jeito oficial de o React ler algo que vive FORA
 * dele (aqui, o localStorage) sem descompasso. No servidor não existe
 * localStorage, então o "retrato do servidor" é null e a caixa só aparece
 * depois de o navegador assumir — assim o HTML do servidor e o do
 * navegador nunca discordam (erro de hidratação).
 */
function useHiddenKeys(): string | null {
  return useSyncExternalStore(subscribe, readHidden, () => null);
}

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
  const hiddenKeys = useHiddenKeys();
  if (hiddenKeys === null) return null;

  const term: Term = TERMS[termKey];
  const hidden = hiddenKeys.split(",").includes(termKey);

  if (hidden) {
    return (
      <div className="-mb-3 flex justify-end">
        <button
          type="button"
          onClick={() => setHidden(termKey, false)}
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
          onClick={() => setHidden(termKey, true)}
          className="inline-flex shrink-0 items-center gap-1 rounded-lg px-2 py-1 text-sm text-muted hover:bg-surface-2 hover:text-ink"
        >
          <X className="h-4 w-4" aria-hidden="true" /> Entendi, esconder
        </button>
      </div>
    </section>
  );
}
