"use client";

import { useOptimistic, useState, useTransition } from "react";
import { cn } from "@/components/ui";
import { updateEmailAlerts } from "./actions";

/**
 * Interruptor com "UI otimista": a chave muda NA HORA, antes de a API
 * responder. Se der erro, useOptimistic volta sozinho ao valor real.
 * É o que faz um app parecer rápido mesmo com a rede lenta.
 */
export function EmailAlertsToggle({ organizationId, initial }: { organizationId: string; initial: boolean }) {
  const [saved, setSaved] = useState(initial);
  const [optimistic, setOptimistic] = useOptimistic(saved);
  const [error, setError] = useState<string>();
  const [, startTransition] = useTransition();

  function toggle() {
    const next = !optimistic;
    startTransition(async () => {
      setOptimistic(next);
      const result = await updateEmailAlerts(organizationId, next);
      if (result.error) {
        setError(result.error);
      } else {
        setError(undefined);
        setSaved(next);
      }
    });
  }

  return (
    <div className="flex items-center gap-3">
      {error ? <span className="text-xs text-danger">{error}</span> : null}
      <span className="text-sm text-muted">{optimistic ? "Ativado" : "Desativado"}</span>
      <button
        type="button"
        role="switch"
        aria-checked={optimistic}
        aria-label="Receber alertas por e-mail"
        onClick={toggle}
        className={cn(
          "relative h-6 w-11 rounded-full transition-colors",
          optimistic ? "bg-accent" : "bg-line-strong",
        )}
      >
        <span
          className={cn(
            "absolute top-0.5 h-5 w-5 rounded-full bg-white shadow transition-transform",
            optimistic ? "translate-x-5" : "translate-x-0.5",
          )}
        />
      </button>
    </div>
  );
}
