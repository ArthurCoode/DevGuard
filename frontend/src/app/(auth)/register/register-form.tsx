"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useActionState } from "react";
import { Alert, Button, Field } from "@/components/ui";
import { register, type FormState } from "../actions";

export function RegisterForm() {
  const next = useSearchParams().get("next") ?? "/";
  const [state, formAction, pending] = useActionState<FormState, FormData>(register, {});
  const errors = state.fieldErrors ?? {};

  return (
    <form action={formAction} className="flex flex-col gap-4" noValidate>
      {state.error ? <Alert>{state.error}</Alert> : null}
      <input type="hidden" name="next" value={next} />
      <Field label="Seu nome" name="name" autoComplete="name" required defaultValue={state.values?.name} error={errors.name} />
      <Field
        label="E-mail"
        name="email"
        type="email"
        autoComplete="email"
        required
        defaultValue={state.values?.email}
        error={errors.email}
      />
      <Field
        label="Senha"
        name="password"
        type="password"
        autoComplete="new-password"
        required
        minLength={8}
        hint="Mínimo de 8 caracteres."
        error={errors.password}
      />
      <Field
        label="Empresa"
        name="organizationName"
        autoComplete="organization"
        required
        defaultValue={state.values?.organizationName}
        error={errors.organizationName}
      />
      <Button type="submit" disabled={pending} className="mt-2 h-10">
        {pending ? "Criando..." : "Criar conta"}
      </Button>
      <p className="text-center text-xs text-faint">
        Ao criar a conta, você concorda com os{" "}
        <Link href="/termos" target="_blank" className="text-link hover:underline">
          Termos de Uso
        </Link>{" "}
        e com a{" "}
        <Link href="/privacidade" target="_blank" className="text-link hover:underline">
          Política de Privacidade
        </Link>
        .
      </p>
    </form>
  );
}
