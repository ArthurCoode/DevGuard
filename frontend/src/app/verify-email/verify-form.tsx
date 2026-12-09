"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useActionState } from "react";
import { BadgeCheck } from "lucide-react";
import { Alert, Button, buttonClasses } from "@/components/ui";
import { verifyEmail, type VerifyState } from "./actions";

export function VerifyEmailForm() {
  const token = useSearchParams().get("token") ?? "";
  const [state, formAction, pending] = useActionState<VerifyState, FormData>(verifyEmail.bind(null, token), {});

  if (state.done) {
    return (
      <div role="status" className="flex flex-col items-center gap-3 text-center">
        <BadgeCheck className="h-10 w-10 text-success" aria-hidden="true" />
        <p className="text-[15px] font-medium text-ink-strong">E-mail confirmado. Obrigado!</p>
        <Link href="/" className={buttonClasses("primary", "w-full")}>
          Ir para o painel
        </Link>
      </div>
    );
  }

  if (!token) {
    return <Alert>Este endereço está incompleto. Abra de novo o link que chegou no seu e-mail.</Alert>;
  }

  return (
    <form action={formAction} className="flex flex-col gap-4">
      {state.error ? <Alert>{state.error}</Alert> : null}
      <Button type="submit" disabled={pending} className="w-full">
        {pending ? "Confirmando..." : "Confirmar meu e-mail"}
      </Button>
    </form>
  );
}
