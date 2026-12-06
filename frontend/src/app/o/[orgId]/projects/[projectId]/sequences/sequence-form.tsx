"use client";

import Link from "next/link";
import { useActionState, useState } from "react";
import { ArrowDown, ArrowUp, Plus, Trash2 } from "lucide-react";
import { Alert, Button, Card, Field, cn } from "@/components/ui";
import type { Sequence } from "@/lib/types";
import { submitWithoutReset } from "@/lib/use-form-action";
import { saveSequence, type SequenceFormState } from "./actions";

type Unit = "s" | "min" | "h";
type StepDraft = { key: number; event: string; amount: string; unit: Unit };

/** 300 s -> { amount: "5", unit: "min" }: mostra o prazo na unidade mais legível. */
function toDraft(seconds: number): Pick<StepDraft, "amount" | "unit"> {
  if (seconds > 0 && seconds % 3600 === 0) return { amount: String(seconds / 3600), unit: "h" };
  if (seconds > 0 && seconds % 60 === 0) return { amount: String(seconds / 60), unit: "min" };
  return { amount: String(seconds), unit: "s" };
}

let nextKey = 0;
const newKey = () => ++nextKey;

/**
 * Formulário de sequência com etapas dinâmicas.
 *
 * As etapas são ESTADO do React (useState), não só inputs soltos: precisamos
 * adicionar, remover e reordenar. Cada etapa tem uma "key" estável — se
 * usássemos o índice como key, ao remover a etapa 2 o React reaproveitaria
 * os inputs errados e os valores "pulariam" de linha.
 */
export function SequenceForm({
  organizationId,
  projectId,
  sequence,
}: {
  organizationId: string;
  projectId: string;
  sequence?: Sequence;
}) {
  const [steps, setSteps] = useState<StepDraft[]>(() =>
    sequence
      ? sequence.steps.map((step) => ({ key: newKey(), event: step.event, ...toDraft(step.withinSeconds) }))
      : [
          { key: newKey(), event: "", amount: "", unit: "min" },
          { key: newKey(), event: "", amount: "5", unit: "min" },
        ],
  );
  const [name, setName] = useState(sequence?.name ?? "");
  const [enabled, setEnabled] = useState(sequence?.enabled ?? true);
  const [state, formAction, pending] = useActionState<SequenceFormState, FormData>(
    saveSequence.bind(null, organizationId, projectId, sequence?.id ?? null),
    {},
  );
  const errors = state.fieldErrors ?? {};

  function update(index: number, patch: Partial<StepDraft>) {
    setSteps((current) => current.map((step, i) => (i === index ? { ...step, ...patch } : step)));
  }

  function move(index: number, direction: -1 | 1) {
    setSteps((current) => {
      const next = [...current];
      [next[index], next[index + direction]] = [next[index + direction], next[index]];
      return next;
    });
  }

  return (
    <form onSubmit={submitWithoutReset(formAction)} className="flex flex-col gap-5" noValidate>
      {state.error ? <Alert>{state.error}</Alert> : null}

      <Card className="flex flex-col gap-4 p-4">
        <Field
          label="Nome"
          name="name"
          value={name}
          onChange={(event) => setName(event.target.value)}
          placeholder="Venda"
          maxLength={120}
          error={errors.name}
        />
        <label className="flex items-center gap-2 text-sm">
          <input
            type="checkbox"
            name="enabled"
            checked={enabled}
            onChange={(event) => setEnabled(event.target.checked)}
            className="h-4 w-4 accent-[var(--color-accent)]"
          />
          Ativa (o DevGuard avalia as operações com esta sequência)
        </label>
      </Card>

      <div>
        <h3 className="text-sm font-semibold">Etapas</h3>
        <p className="mb-3 mt-1 text-xs text-muted">
          A 1ª etapa é o <strong className="text-ink">gatilho</strong>: quando ela chega, o relógio começa. Os prazos das
          outras contam <strong className="text-ink">a partir do gatilho</strong> (ex.: &quot;nota fiscal em até 5 min
          depois do pedido&quot;).
        </p>
        {errors.steps ? <Alert>{errors.steps}</Alert> : null}

        <ol className="mt-2 flex flex-col gap-2">
          {steps.map((step, index) => (
            <li key={step.key}>
              <Card className="flex flex-wrap items-start gap-3 p-3">
                <span className="mt-2 flex h-6 w-6 shrink-0 items-center justify-center rounded-full bg-surface-2 text-xs font-semibold text-muted">
                  {index + 1}
                </span>
                <div className="min-w-56 flex-1">
                  <label className="sr-only" htmlFor={`step-${step.key}`}>
                    Evento da etapa {index + 1}
                  </label>
                  <input
                    id={`step-${step.key}`}
                    name="stepEvent"
                    value={step.event}
                    onChange={(event) => update(index, { event: event.target.value })}
                    placeholder={index === 0 ? "order.created" : "payment.approved"}
                    className={cn(
                      "h-10 w-full rounded-md border bg-canvas px-3 font-mono text-sm text-ink outline-none placeholder:text-faint focus:border-accent",
                      errors[`steps.${index}.event`] ? "border-danger" : "border-line-strong",
                    )}
                  />
                  {errors[`steps.${index}.event`] ? (
                    <p className="mt-1 text-xs text-danger">{errors[`steps.${index}.event`]}</p>
                  ) : null}
                </div>

                {index === 0 ? (
                  <span className="mt-2.5 w-44 text-xs text-faint">gatilho · sem prazo</span>
                ) : (
                  <div className="w-44">
                    <div className="flex items-center gap-1.5">
                      <span className="text-xs text-muted">em até</span>
                      <input
                        name="stepAmount"
                        type="number"
                        min={1}
                        value={step.amount}
                        onChange={(event) => update(index, { amount: event.target.value })}
                        aria-label={`Prazo da etapa ${index + 1}`}
                        className={cn(
                          "h-10 w-16 rounded-md border bg-canvas px-2 text-sm text-ink outline-none focus:border-accent",
                          errors[`steps.${index}.withinSeconds`] ? "border-danger" : "border-line-strong",
                        )}
                      />
                      <select
                        name="stepUnit"
                        value={step.unit}
                        onChange={(event) => update(index, { unit: event.target.value as Unit })}
                        aria-label={`Unidade do prazo da etapa ${index + 1}`}
                        className="h-10 rounded-md border border-line-strong bg-canvas px-1.5 text-sm text-ink outline-none focus:border-accent"
                      >
                        <option value="s">s</option>
                        <option value="min">min</option>
                        <option value="h">h</option>
                      </select>
                    </div>
                    {errors[`steps.${index}.withinSeconds`] ? (
                      <p className="mt-1 text-xs text-danger">{errors[`steps.${index}.withinSeconds`]}</p>
                    ) : null}
                  </div>
                )}
                {/* A 1ª etapa não tem prazo, mas as listas precisam ter o mesmo tamanho. */}
                {index === 0 ? (
                  <>
                    <input type="hidden" name="stepAmount" value="0" />
                    <input type="hidden" name="stepUnit" value="s" />
                  </>
                ) : null}

                <div className="mt-1 flex items-center gap-0.5">
                  <IconButton label="Subir etapa" disabled={index === 0} onClick={() => move(index, -1)}>
                    <ArrowUp className="h-4 w-4" />
                  </IconButton>
                  <IconButton label="Descer etapa" disabled={index === steps.length - 1} onClick={() => move(index, 1)}>
                    <ArrowDown className="h-4 w-4" />
                  </IconButton>
                  <IconButton
                    label="Remover etapa"
                    disabled={steps.length <= 2}
                    onClick={() => setSteps((current) => current.filter((_, i) => i !== index))}
                  >
                    <Trash2 className="h-4 w-4" />
                  </IconButton>
                </div>
              </Card>
            </li>
          ))}
        </ol>

        {steps.length < 20 ? (
          <Button
            type="button"
            variant="ghost"
            className="mt-2"
            onClick={() => setSteps((current) => [...current, { key: newKey(), event: "", amount: "", unit: "min" }])}
          >
            <Plus className="h-4 w-4" /> Adicionar etapa
          </Button>
        ) : null}
      </div>

      <div className="flex items-center gap-3">
        <Button type="submit" disabled={pending}>
          {pending ? "Salvando..." : sequence ? "Salvar alterações" : "Criar sequência"}
        </Button>
        <Link href={`/o/${organizationId}/projects/${projectId}/sequences`} className="text-sm text-muted hover:text-ink">
          Cancelar
        </Link>
      </div>
    </form>
  );
}

function IconButton({
  label,
  disabled,
  onClick,
  children,
}: {
  label: string;
  disabled?: boolean;
  onClick: () => void;
  children: React.ReactNode;
}) {
  return (
    <button
      type="button"
      aria-label={label}
      title={label}
      disabled={disabled}
      onClick={onClick}
      className="rounded-md p-1.5 text-muted transition-colors hover:bg-surface-2 hover:text-ink disabled:pointer-events-none disabled:opacity-30"
    >
      {children}
    </button>
  );
}
