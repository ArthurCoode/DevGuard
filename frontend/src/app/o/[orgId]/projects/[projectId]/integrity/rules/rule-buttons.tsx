"use client";

import { useState, useTransition } from "react";
import { Pause, Play, PlayCircle } from "lucide-react";
import { Button } from "@/components/ui";
import type { IntegrityRun } from "@/lib/types";
import { deleteIntegrityRule, runIntegrityRule, toggleIntegrityRule } from "./actions";

type Props = { organizationId: string; projectId: string; ruleId: string };

/**
 * "Executar agora". A API é síncrona: o botão fica em "Executando..." até a
 * comparação terminar, e então mostra o resumo. A página inteira também se
 * atualiza (revalidateIntegrity na action), trazendo a execução nova no histórico.
 */
export function RunNowButton({ organizationId, projectId, ruleId, compact = false }: Props & { compact?: boolean }) {
  const [pending, startTransition] = useTransition();
  const [run, setRun] = useState<IntegrityRun>();
  const [error, setError] = useState<string>();

  return (
    <span className="inline-flex flex-wrap items-center gap-2">
      <Button
        variant={compact ? "ghost" : "secondary"}
        className={compact ? "h-7 px-2 text-xs" : undefined}
        disabled={pending}
        onClick={() =>
          startTransition(async () => {
            const result = await runIntegrityRule(organizationId, projectId, ruleId);
            setRun(result.run);
            setError(result.error);
          })
        }
      >
        <PlayCircle className={compact ? "h-3.5 w-3.5" : "h-4 w-4"} /> {pending ? "Executando..." : "Executar agora"}
      </Button>
      {error ? <span className="text-xs text-danger">{error}</span> : null}
      {run && !compact ? (
        <span role="status" className={run.status === "FAILED" ? "text-xs text-danger" : "text-xs text-muted"}>
          {run.status === "FAILED"
            ? run.error
            : `${run.analyzed ?? 0} registros conferidos: ${run.divergences ?? 0} ${run.divergences === 1 ? "não bate" : "não batem"} (${run.newDivergences ?? 0} ${run.newDivergences === 1 ? "novo" : "novos"})`}
        </span>
      ) : null}
    </span>
  );
}

export function ToggleRuleButton({ organizationId, projectId, ruleId, enabled }: Props & { enabled: boolean }) {
  const [pending, startTransition] = useTransition();
  const [error, setError] = useState<string>();
  return (
    <>
      {error ? <span className="text-xs text-danger">{error}</span> : null}
      <Button
        variant="ghost"
        className="h-7 px-2 text-xs"
        disabled={pending}
        onClick={() => startTransition(async () => setError((await toggleIntegrityRule(organizationId, projectId, ruleId)).error))}
      >
        {enabled ? <Pause className="h-3.5 w-3.5" /> : <Play className="h-3.5 w-3.5" />}
        {pending ? "..." : enabled ? "Pausar" : "Ativar"}
      </Button>
    </>
  );
}

export function DeleteRuleButton({ organizationId, projectId, ruleId }: Props) {
  const [confirming, setConfirming] = useState(false);
  const [pending, startTransition] = useTransition();
  const [error, setError] = useState<string>();

  if (!confirming) {
    return (
      <Button variant="danger" onClick={() => setConfirming(true)}>
        Excluir regra
      </Button>
    );
  }
  return (
    <div className="flex flex-wrap items-center gap-2">
      <span className="text-sm text-muted">Apaga também o histórico e os dados que não batem desta regra. Confirmar?</span>
      <Button
        variant="danger"
        disabled={pending}
        onClick={() => startTransition(async () => setError((await deleteIntegrityRule(organizationId, projectId, ruleId)).error))}
      >
        {pending ? "Excluindo..." : "Sim, excluir"}
      </Button>
      <Button variant="ghost" onClick={() => setConfirming(false)} disabled={pending}>
        Cancelar
      </Button>
      {error ? <span className="text-xs text-danger">{error}</span> : null}
    </div>
  );
}
