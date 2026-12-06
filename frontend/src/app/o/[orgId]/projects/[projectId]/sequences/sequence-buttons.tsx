"use client";

import { useState, useTransition } from "react";
import { Pause, Play } from "lucide-react";
import { Button } from "@/components/ui";
import { deleteSequence, toggleSequence } from "./actions";

export function ToggleSequenceButton({
  organizationId,
  projectId,
  sequenceId,
  enabled,
}: {
  organizationId: string;
  projectId: string;
  sequenceId: string;
  enabled: boolean;
}) {
  const [pending, startTransition] = useTransition();
  const [error, setError] = useState<string>();

  return (
    <>
      {error ? <span className="text-xs text-danger">{error}</span> : null}
      <Button
        variant="ghost"
        className="h-7 px-2 text-xs"
        disabled={pending}
        onClick={() =>
          startTransition(async () => setError((await toggleSequence(organizationId, projectId, sequenceId)).error))
        }
      >
        {enabled ? <Pause className="h-3.5 w-3.5" /> : <Play className="h-3.5 w-3.5" />}
        {pending ? "..." : enabled ? "Pausar" : "Ativar"}
      </Button>
    </>
  );
}

/** Excluir não tem volta: primeiro clique pede confirmação. */
export function DeleteSequenceButton({ organizationId, projectId, sequenceId }: { organizationId: string; projectId: string; sequenceId: string }) {
  const [confirming, setConfirming] = useState(false);
  const [pending, startTransition] = useTransition();
  const [error, setError] = useState<string>();

  if (!confirming) {
    return (
      <Button variant="danger" onClick={() => setConfirming(true)}>
        Excluir sequência
      </Button>
    );
  }
  return (
    <div className="flex flex-wrap items-center gap-2">
      <span className="text-sm text-muted">As operações deixam de ser avaliadas por ela. Confirmar?</span>
      <Button
        variant="danger"
        disabled={pending}
        onClick={() =>
          startTransition(async () => setError((await deleteSequence(organizationId, projectId, sequenceId)).error))
        }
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
