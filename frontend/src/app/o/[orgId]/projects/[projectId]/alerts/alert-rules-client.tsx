"use client";

import { useActionState, useId, useState, useTransition } from "react";
import { Pause, Play, Plus, Trash2 } from "lucide-react";
import { Alert, Button, Card, Field } from "@/components/ui";
import { RULE_TYPES } from "@/lib/alert-rules";
import type { AlertRule, AlertRuleType } from "@/lib/types";
import { submitWithoutReset } from "@/lib/use-form-action";
import { createAlertRule, deleteAlertRule, toggleAlertRule, type RuleFormState } from "./actions";


export function CreateRuleForm({ organizationId, projectId }: { organizationId: string; projectId: string }) {
  const [state, formAction, pending] = useActionState<RuleFormState, FormData>(
    createAlertRule.bind(null, organizationId, projectId),
    {},
  );
  // O tipo é controlado: o campo "Quantidade" some quando o tipo é "Nenhum evento".
  const [type, setType] = useState<AlertRuleType>("OPERATIONS_STALLED");
  const errors = state.fieldErrors ?? {};
  const typeId = useId();

  return (
    <Card className="p-4">
      {/* key: depois de criar com sucesso, o formulário "renasce" vazio. */}
      <form key={state.createdAt} onSubmit={submitWithoutReset(formAction)} className="flex flex-col gap-3" noValidate>
        <p className="text-sm font-medium">Nova regra</p>
        {state.error ? <Alert>{state.error}</Alert> : null}
        <div className="grid gap-3 md:grid-cols-[1.3fr_1.2fr_0.7fr_0.7fr_auto] md:items-start">
          <Field label="Nome" name="name" placeholder="Vendas paradas" maxLength={120} defaultValue={state.values?.name} error={errors.name} />
          <div className="flex flex-col gap-1.5">
            <label htmlFor={typeId} className="text-sm font-medium">
              Quando
            </label>
            <select
              id={typeId}
              name="type"
              value={type}
              onChange={(event) => setType(event.target.value as AlertRuleType)}
              className="h-10 rounded-md border border-line-strong bg-canvas px-2 text-sm text-ink outline-none focus:border-accent"
            >
              {Object.entries(RULE_TYPES).map(([value, { label }]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>
          </div>
          {type === "NO_EVENTS" ? (
            <div className="hidden md:block" />
          ) : (
            <Field
              label="Quantidade"
              name="threshold"
              type="number"
              min={1}
              defaultValue={state.values?.threshold || "1"}
              error={errors.threshold}
            />
          )}
          <Field
            label="Janela (min)"
            name="windowMinutes"
            type="number"
            min={1}
            max={1440}
            defaultValue={state.values?.windowMinutes || "15"}
            error={errors.windowMinutes}
          />
          <Button type="submit" disabled={pending} className="md:mt-[26px] md:h-10">
            <Plus className="h-4 w-4" /> {pending ? "Criando..." : "Criar"}
          </Button>
        </div>
        <p className="text-xs text-faint">{RULE_TYPES[type].help}</p>
      </form>
    </Card>
  );
}

export function RuleActions({ organizationId, projectId, rule }: { organizationId: string; projectId: string; rule: AlertRule }) {
  const [pending, startTransition] = useTransition();
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<string>();

  const run = (action: () => Promise<{ error?: string }>) =>
    startTransition(async () => {
      const result = await action();
      setError(result.error);
    });

  if (confirming) {
    return (
      <span className="inline-flex items-center gap-2">
        <span className="text-xs text-muted">Apaga também o histórico de alertas.</span>
        <Button variant="danger" className="h-7 px-2 text-xs" disabled={pending} onClick={() => run(() => deleteAlertRule(organizationId, projectId, rule.id))}>
          {pending ? "Excluindo..." : "Confirmar"}
        </Button>
        <Button variant="ghost" className="h-7 px-2 text-xs" onClick={() => setConfirming(false)} disabled={pending}>
          Cancelar
        </Button>
      </span>
    );
  }

  return (
    <span className="inline-flex items-center gap-1">
      {error ? <span className="text-xs text-danger">{error}</span> : null}
      <Button variant="ghost" className="h-7 px-2 text-xs" disabled={pending} onClick={() => run(() => toggleAlertRule(organizationId, projectId, rule))}>
        {rule.enabled ? <Pause className="h-3.5 w-3.5" /> : <Play className="h-3.5 w-3.5" />}
        {rule.enabled ? "Pausar" : "Ativar"}
      </Button>
      <Button variant="ghost" className="h-7 px-2 text-xs" aria-label={`Excluir ${rule.name}`} onClick={() => setConfirming(true)}>
        <Trash2 className="h-3.5 w-3.5" />
      </Button>
    </span>
  );
}
