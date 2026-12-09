"use client";

import { useActionState } from "react";
import { MailCheck } from "lucide-react";
import { Alert, Button, Field } from "@/components/ui";
import { forgotPassword, type ForgotState } from "../actions";

export function ForgotPasswordForm() {
  const [state, formAction, pending] = useActionState<ForgotState, FormData>(forgotPassword, {});

  if (state.sent) {
    // Mesma mensagem exista ou não a conta (ver a action).
    return (
      <div role="status" className="flex flex-col items-center gap-3 rounded-lg border border-success/40 bg-success/8 p-5 text-center">
        <MailCheck className="h-8 w-8 text-success" aria-hidden="true" />
        <p className="text-[15px] font-medium text-ink-strong">Pronto! Confira seu e-mail.</p>
        <p className="text-sm text-muted">
          Se existir uma conta com <strong className="text-ink">{state.values?.email}</strong>, mandamos um link que vale por{" "}
          <strong className="text-ink">30 minutos</strong>. Não chegou? Olhe a pasta de spam.
        </p>
      </div>
    );
  }

  return (
    <form action={formAction} className="flex flex-col gap-4" noValidate>
      {state.error ? <Alert>{state.error}</Alert> : null}
      <Field
        label="E-mail"
        name="email"
        type="email"
        autoComplete="email"
        required
        defaultValue={state.values?.email}
        error={state.fieldErrors?.email}
      />
      <Button type="submit" disabled={pending} className="mt-2">
        {pending ? "Enviando..." : "Mandar link"}
      </Button>
    </form>
  );
}
