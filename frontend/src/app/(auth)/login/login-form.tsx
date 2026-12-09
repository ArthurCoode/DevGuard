"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useActionState } from "react";
import { Alert, Button, Field } from "@/components/ui";
import { login, type FormState } from "../actions";

/**
 * "use client": este componente roda no navegador porque precisa de estado
 * (useActionState guarda o resultado da última tentativa e o "carregando").
 * A lógica de verdade continua no servidor, na Server Action login().
 */
export function LoginForm() {
  const searchParams = useSearchParams();
  const [state, formAction, pending] = useActionState<FormState, FormData>(login, {});

  return (
    <form action={formAction} className="flex flex-col gap-4" noValidate>
      {searchParams.get("expired") ? <Alert>Sua sessão expirou. Entre novamente.</Alert> : null}
      {searchParams.get("reset") ? <Alert tone="success">Senha trocada! Entre com a senha nova.</Alert> : null}
      {state.error ? <Alert>{state.error}</Alert> : null}

      <input type="hidden" name="next" value={searchParams.get("next") ?? "/"} />
      <Field
        label="E-mail"
        name="email"
        type="email"
        autoComplete="email"
        required
        defaultValue={state.values?.email}
        error={state.fieldErrors?.email}
      />
      <Field
        label="Senha"
        name="password"
        type="password"
        autoComplete="current-password"
        required
        error={state.fieldErrors?.password}
      />
      <Link href="/forgot-password" className="-mt-2 self-end text-sm text-link hover:underline">
        Esqueci minha senha
      </Link>
      <Button type="submit" disabled={pending} className="mt-2 h-10">
        {pending ? "Entrando..." : "Entrar"}
      </Button>
    </form>
  );
}
