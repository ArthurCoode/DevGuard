"use client";

import Link from "next/link";
import { useActionState } from "react";
import { logout } from "@/app/(auth)/actions";
import { Alert, Button, buttonClasses } from "@/components/ui";
import { acceptInvitation, type AcceptState } from "./actions";

export function AcceptInvitationForm({ token }: { token: string }) {
  const [state, formAction, pending] = useActionState<AcceptState, FormData>(acceptInvitation.bind(null, token), {});

  return (
    <div className="flex flex-col gap-4">
      {state.error ? <Alert>{state.error}</Alert> : null}

      {state.reason === "wrong-email" ? (
        // A saída certa para "conta errada": sair e voltar para ESTE convite.
        <form action={logout}>
          <input type="hidden" name="next" value={`/invite/${token}`} />
          <Button type="submit" className="w-full">
            Sair e entrar com o e-mail convidado
          </Button>
        </form>
      ) : state.reason === "already-member" || state.reason === "invalid" ? (
        <Link href="/" className={buttonClasses("primary", "w-full")}>
          Ir para o painel
        </Link>
      ) : (
        <form action={formAction}>
          <Button type="submit" disabled={pending} className="w-full">
            {pending ? "Entrando..." : "Aceitar convite e entrar"}
          </Button>
        </form>
      )}
    </div>
  );
}
