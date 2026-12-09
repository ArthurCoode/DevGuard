"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useActionState } from "react";
import { Alert, Button, Field } from "@/components/ui";
import { resetPassword, type FormState } from "../actions";

export function ResetPasswordForm() {
  const token = useSearchParams().get("token") ?? "";
  const [state, formAction, pending] = useActionState<FormState, FormData>(resetPassword, {});
  const errors = state.fieldErrors ?? {};

  if (!token) {
    return (
      <div className="flex flex-col gap-4">
        <Alert>Este endereço está incompleto. Abra de novo o link que chegou no seu e-mail.</Alert>
        <Link href="/forgot-password" className="text-center text-sm font-medium text-link hover:underline">
          Pedir um link novo
        </Link>
      </div>
    );
  }

  return (
    <form action={formAction} className="flex flex-col gap-4" noValidate>
      {state.error ? (
        <div className="flex flex-col gap-2">
          <Alert>{state.error}</Alert>
          <Link href="/forgot-password" className="text-sm font-medium text-link hover:underline">
            Pedir um link novo
          </Link>
        </div>
      ) : null}
      <input type="hidden" name="token" value={token} />
      <Field
        label="Senha nova"
        name="password"
        type="password"
        autoComplete="new-password"
        required
        minLength={8}
        hint="Mínimo de 8 caracteres."
        error={errors.password}
      />
      <Field label="Repita a senha nova" name="confirm" type="password" autoComplete="new-password" required error={errors.confirm} />
      <Button type="submit" disabled={pending} className="mt-2">
        {pending ? "Salvando..." : "Salvar senha nova"}
      </Button>
    </form>
  );
}
