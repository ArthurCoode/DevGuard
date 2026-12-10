"use client";

import { useActionState, useState } from "react";
import { Alert, Button, Field } from "@/components/ui";
import { deleteAccount, type DeleteState } from "./actions";

/** Fechado por padrão: excluir a conta é irreversível, então pede um clique a mais antes de mostrar o formulário. */
export function DeleteAccount() {
  const [open, setOpen] = useState(false);
  const [state, action, pending] = useActionState<DeleteState, FormData>(deleteAccount, {});

  if (!open) {
    return (
      <div>
        <Button type="button" variant="danger" onClick={() => setOpen(true)}>
          Excluir minha conta
        </Button>
      </div>
    );
  }
  return (
    <form action={action} className="flex flex-col gap-3" noValidate>
      {state.error ? <Alert>{state.error}</Alert> : null}
      <Field
        label="Sua senha"
        name="password"
        type="password"
        autoComplete="current-password"
        error={state.fieldErrors?.password}
      />
      <Field
        label="Digite EXCLUIR para confirmar"
        name="confirmation"
        autoComplete="off"
        spellCheck={false}
        defaultValue={state.values?.confirmation}
        error={state.fieldErrors?.confirmation}
      />
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="danger" disabled={pending}>
          {pending ? "Excluindo..." : "Excluir definitivamente"}
        </Button>
        <Button type="button" variant="ghost" onClick={() => setOpen(false)} disabled={pending}>
          Cancelar
        </Button>
      </div>
    </form>
  );
}
