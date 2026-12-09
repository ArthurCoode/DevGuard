"use client";

import { useState, useTransition } from "react";
import { Alert, Button } from "@/components/ui";
import { resendVerification, revokeSession, sendPasswordLink, type AccountState } from "./actions";

/** Botão que chama uma action e mostra o resultado embaixo (sucesso em verde, erro em vermelho). */
export function ActionButton({
  action,
  label,
  pendingLabel,
}: {
  action: "resendVerification" | "sendPasswordLink";
  label: string;
  pendingLabel: string;
}) {
  const [result, setResult] = useState<AccountState>({});
  const [pending, startTransition] = useTransition();
  // Recebe o NOME da action (texto serializável), não a função: props de
  // Server -> Client Component precisam ser dados simples.
  const run = action === "resendVerification" ? resendVerification : sendPasswordLink;

  return (
    <div className="flex flex-col items-start gap-2">
      <Button variant="secondary" disabled={pending} onClick={() => startTransition(async () => setResult(await run()))}>
        {pending ? pendingLabel : label}
      </Button>
      {result.ok ? <Alert tone="success">{result.ok}</Alert> : null}
      {result.error ? <Alert>{result.error}</Alert> : null}
    </div>
  );
}

export function RevokeSessionButton({ sessionId, device }: { sessionId: string; device: string }) {
  const [error, setError] = useState<string>();
  const [pending, startTransition] = useTransition();
  return (
    <div className="flex items-center gap-2">
      {error ? (
        <span role="alert" className="text-sm text-danger">
          {error}
        </span>
      ) : null}
      <Button
        variant="ghost"
        className="h-9 px-3 text-sm"
        disabled={pending}
        aria-label={`Desconectar ${device}`}
        onClick={() =>
          startTransition(async () => {
            const result = await revokeSession(sessionId);
            setError(result.error);
          })
        }
      >
        {pending ? "Desconectando..." : "Desconectar"}
      </Button>
    </div>
  );
}
