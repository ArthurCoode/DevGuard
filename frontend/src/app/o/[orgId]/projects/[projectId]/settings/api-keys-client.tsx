"use client";

import { useActionState, useState, useTransition } from "react";
import { Check, Copy } from "lucide-react";
import { Alert, Button, Card, Field } from "@/components/ui";
import { createApiKey, revokeApiKey, type ApiKeyState } from "../../actions";

export function CreateApiKeyForm({ organizationId, projectId }: { organizationId: string; projectId: string }) {
  const [state, formAction, pending] = useActionState<ApiKeyState, FormData>(
    createApiKey.bind(null, organizationId, projectId),
    {},
  );

  return (
    <Card className="p-4">
      <form action={formAction} className="flex flex-col gap-3" noValidate>
        {state.error ? <Alert>{state.error}</Alert> : null}
        <div className="flex flex-wrap items-start gap-3">
          <Field
            label="Nova chave"
            name="name"
            placeholder="backend-producao"
            maxLength={80}
            className="min-w-64 flex-1"
            defaultValue={state.values?.name}
            error={state.fieldErrors?.name}
          />
          <Button type="submit" disabled={pending} className="mt-[26px] h-10">
            {pending ? "Gerando..." : "Gerar chave"}
          </Button>
        </div>
      </form>
      {state.created ? <NewKey value={state.created.key} /> : null}
    </Card>
  );
}

/**
 * A chave completa aparece UMA vez. O banco guarda só o hash (como uma
 * senha), então nem a DevGuard consegue mostrá-la de novo depois.
 */
function NewKey({ value }: { value: string }) {
  const [copied, setCopied] = useState(false);

  async function copy() {
    await navigator.clipboard.writeText(value);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  }

  return (
    <div className="mt-4 rounded-md border border-accent/40 bg-accent/5 p-3">
      <p className="mb-2 text-sm font-medium text-link">Copie agora: esta chave não será exibida novamente.</p>
      <div className="flex items-center gap-2">
        <code className="min-w-0 flex-1 truncate rounded bg-canvas px-2 py-1.5 font-mono text-xs">{value}</code>
        <Button type="button" variant="secondary" onClick={copy} aria-label="Copiar chave">
          {copied ? <Check className="h-4 w-4 text-success" /> : <Copy className="h-4 w-4" />}
          {copied ? "Copiada" : "Copiar"}
        </Button>
      </div>
      <p className="mt-2 text-[15px] text-ink">
        Copie agora e entregue a quem cuida do seu sistema: por segurança, a chave não aparece de novo.
      </p>
      <p className="mt-1 text-xs text-faint">
        Para quem programa: envie no header <code className="font-mono text-muted">X-API-Key</code> para{" "}
        <code className="font-mono text-muted">POST /api/ingest/events</code>.
      </p>
    </div>
  );
}

/** Revogar não tem volta: o primeiro clique só pede confirmação. */
export function RevokeApiKeyButton({ organizationId, projectId, keyId }: { organizationId: string; projectId: string; keyId: string }) {
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<string>();
  const [pending, startTransition] = useTransition();

  if (!confirming) {
    return (
      <Button variant="ghost" className="h-7 px-2 text-xs" onClick={() => setConfirming(true)}>
        Revogar
      </Button>
    );
  }

  return (
    <span className="inline-flex items-center gap-2">
      {error ? <span className="text-xs text-danger">{error}</span> : null}
      <Button
        variant="danger"
        className="h-7 px-2 text-xs"
        disabled={pending}
        onClick={() =>
          startTransition(async () => {
            const result = await revokeApiKey(organizationId, projectId, keyId);
            setError(result.error);
            if (!result.error) setConfirming(false);
          })
        }
      >
        {pending ? "Revogando..." : "Confirmar"}
      </Button>
      <Button variant="ghost" className="h-7 px-2 text-xs" onClick={() => setConfirming(false)} disabled={pending}>
        Cancelar
      </Button>
    </span>
  );
}
