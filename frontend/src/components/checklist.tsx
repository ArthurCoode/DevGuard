"use client";

import Link from "next/link";
import { Check, ChevronDown, ChevronUp, Rocket } from "lucide-react";
import { buttonClasses, cn } from "@/components/ui";
import type { OnboardingStep } from "@/lib/onboarding";
import { useLocalFlag } from "@/lib/use-local-flag";

const STORAGE_KEY = "devguard:checklist-collapsed";

/**
 * O guia "Primeiros passos" de um projeto.
 *
 * Decisões de UX (pensando em quem nunca usou um sistema assim):
 *  - UM botão laranja só: o do PRÓXIMO passo. Com 7 botões iguais a pessoa
 *    não sabe por onde começar; com um destacado, ela só segue o caminho.
 *  - Os outros passos pendentes têm link discreto: quem já sabe o que quer
 *    pode pular a ordem.
 *  - Barra de progresso: ver "3 de 7" anda dá vontade de terminar
 *    (efeito de progresso visível).
 *  - Recolhível, porque depois de entender a pessoa quer a tela livre.
 *
 * Recebe os passos prontos do servidor (dados simples, serializáveis): este
 * componente só cuida da interação (recolher/expandir).
 */
export function Checklist({ projectId, steps }: { projectId: string; steps: OnboardingStep[] }) {
  const [collapsed, setCollapsed] = useLocalFlag(STORAGE_KEY, projectId);
  if (collapsed === null) return null;

  const done = steps.filter((step) => step.done).length;
  const percent = Math.round((done / steps.length) * 100);
  const next = steps.find((step) => !step.done);

  return (
    <section aria-label="Primeiros passos" className="rounded-xl border border-line bg-surface p-4 shadow-sm shadow-black/20 sm:p-5">
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <Rocket className="h-5 w-5 text-faint" aria-hidden="true" />
        <div className="min-w-0 flex-1">
          <h2 className="text-base font-semibold">Primeiros passos</h2>
          <p className="text-sm text-muted">
            {done} de {steps.length} concluídos
            {collapsed && next ? <> · próximo: {next.title.toLowerCase()}</> : null}
          </p>
        </div>
        <button
          type="button"
          onClick={() => setCollapsed(!collapsed)}
          aria-expanded={!collapsed}
          className="inline-flex items-center gap-1 rounded-lg px-2 py-1 text-sm text-muted hover:bg-surface-2 hover:text-ink"
        >
          {collapsed ? (
            <>
              <ChevronDown className="h-4 w-4" aria-hidden="true" /> Mostrar guia
            </>
          ) : (
            <>
              <ChevronUp className="h-4 w-4" aria-hidden="true" /> Recolher
            </>
          )}
        </button>
      </div>

      {/* Verde (sucesso) e não laranja: progresso é estado, não ação. */}
      <div
        role="progressbar"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={percent}
        aria-label="Progresso dos primeiros passos"
        className="mt-3 h-2 overflow-hidden rounded-full bg-surface-2"
      >
        <div className="h-full rounded-full bg-success transition-[width] duration-500" style={{ width: `${percent}%` }} />
      </div>

      {collapsed ? null : (
        <ol className="mt-4 flex flex-col divide-y divide-line">
          {steps.map((step, index) => {
            const isNext = step === next;
            return (
              <li key={step.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 py-3 first:pt-0 last:pb-0">
                <span
                  aria-hidden="true"
                  className={cn(
                    "flex h-7 w-7 shrink-0 items-center justify-center rounded-full text-sm font-semibold",
                    step.done
                      ? "bg-success/15 text-success"
                      : isNext
                        ? "border-2 border-accent text-ink-strong"
                        : "border border-line-strong text-muted",
                  )}
                >
                  {step.done ? <Check className="h-4 w-4" /> : index + 1}
                </span>
                <div className="min-w-0 flex-1">
                  <p className={cn("text-[15px] font-medium", step.done ? "text-muted line-through decoration-line-strong" : "text-ink-strong")}>
                    {step.title}
                    {step.optional && !step.done ? (
                      <span className="ml-2 rounded-full bg-surface-2 px-2 py-0.5 text-xs font-normal text-muted no-underline">
                        opcional
                      </span>
                    ) : null}
                    <span className="sr-only">{step.done ? " (concluído)" : " (pendente)"}</span>
                  </p>
                  {step.done ? null : <p className="text-sm text-muted">{step.description}</p>}
                </div>
                {step.done ? null : isNext ? (
                  <Link href={step.href} className={buttonClasses("primary")}>
                    {step.action}
                  </Link>
                ) : (
                  <Link href={step.href} className="text-sm font-medium text-link hover:underline">
                    {step.action}
                  </Link>
                )}
              </li>
            );
          })}
        </ol>
      )}
    </section>
  );
}
