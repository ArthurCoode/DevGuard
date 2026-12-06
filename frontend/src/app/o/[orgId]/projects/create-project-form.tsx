"use client";

import { useActionState } from "react";
import { Plus } from "lucide-react";
import { Alert, Button, Card, Field } from "@/components/ui";
import { createProject, type ActionState } from "./actions";

export function CreateProjectForm({ organizationId }: { organizationId: string }) {
  // bind() "fixa" o primeiro argumento da Server Action: o formulário só
  // envia os campos; o id da organização já vai embutido.
  const [state, formAction, pending] = useActionState<ActionState, FormData>(
    createProject.bind(null, organizationId),
    {},
  );

  return (
    <Card className="p-4">
      <form action={formAction} className="flex flex-col gap-3" noValidate>
        <p className="text-sm font-medium">Novo projeto</p>
        {state.error ? <Alert>{state.error}</Alert> : null}
        <div className="grid gap-3 sm:grid-cols-[1fr_2fr_auto] sm:items-start">
          <Field label="Nome" name="name" placeholder="Loja Virtual" required maxLength={120} defaultValue={state.values?.name} error={state.fieldErrors?.name} />
          <Field label="Descrição (opcional)" name="description" placeholder="Checkout, pagamentos e emissão de nota" maxLength={2000} defaultValue={state.values?.description} />
          <Button type="submit" disabled={pending} className="sm:mt-[26px] sm:h-10">
            <Plus className="h-4 w-4" />
            {pending ? "Criando..." : "Criar"}
          </Button>
        </div>
        <p className="text-xs text-faint">O projeto já nasce com os ambientes Development, Staging e Production.</p>
      </form>
    </Card>
  );
}
