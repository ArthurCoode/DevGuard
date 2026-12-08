"use client";

import { useActionState, useState, useTransition } from "react";
import { Check, Copy, UserPlus } from "lucide-react";
import { Alert, Button, Card, Field, SelectField } from "@/components/ui";
import { ROLE_LABEL } from "@/lib/format";
import type { Role } from "@/lib/types";
import {
  changeRole,
  inviteMember,
  leaveOrganization,
  removeMember,
  revokeInvitation,
  type InviteState,
} from "./actions";

/** O que cada papel pode fazer, em uma linha — aparece no formulário de convite. */
const ROLE_HINT: Record<Role, string> = {
  VIEWER: "Só consulta: vê tudo, não muda nada.",
  DEVELOPER: "Consulta e cuida dos problemas e dos dados que não batem.",
  ADMIN: "Configura tudo: projetos, chaves, regras e equipe.",
  OWNER: "Controle total, inclusive sobre outros donos.",
};

export function InviteForm({ organizationId, roles }: { organizationId: string; roles: Role[] }) {
  const [state, formAction, pending] = useActionState<InviteState, FormData>(inviteMember.bind(null, organizationId), {});
  const [role, setRole] = useState<Role>((state.values?.role as Role) ?? "VIEWER");

  return (
    <Card className="p-4 sm:p-5">
      <h2 className="flex items-center gap-2 text-base font-semibold">
        <UserPlus className="h-5 w-5 text-faint" aria-hidden="true" /> Convidar alguém
      </h2>
      <form action={formAction} className="mt-3 flex flex-col gap-3" noValidate>
        {state.error ? <Alert>{state.error}</Alert> : null}
        <div className="flex flex-wrap items-start gap-3">
          <Field
            label="E-mail da pessoa"
            name="email"
            type="email"
            autoComplete="off"
            placeholder="maria@suaempresa.com"
            className="min-w-64 flex-1"
            defaultValue={state.values?.email}
            error={state.fieldErrors?.email}
          />
          <SelectField
            label="Papel"
            name="role"
            value={role}
            onChange={(event) => setRole(event.target.value as Role)}
            className="w-44"
            error={state.fieldErrors?.role}
          >
            {roles.map((item) => (
              <option key={item} value={item}>
                {ROLE_LABEL[item]}
              </option>
            ))}
          </SelectField>
          <Button type="submit" disabled={pending} className="mt-[26px]">
            {pending ? "Criando convite..." : "Criar convite"}
          </Button>
        </div>
        <p className="text-sm text-muted">{ROLE_HINT[role]}</p>
      </form>
      {/* key: um convite novo monta outro bloco (o "Copiado" do anterior não fica marcado). */}
      {state.created ? <InviteLink key={state.created.token} token={state.created.token} email={state.created.invitation.email} /> : null}
    </Card>
  );
}

/**
 * O link do convite aparece UMA vez (o banco só guarda o hash do token).
 * O endereço completo é montado AQUI, no navegador, com a origem real da
 * página — assim funciona igual em localhost, homologação ou produção, sem
 * configurar "URL pública" em lugar nenhum.
 */
function InviteLink({ token, email }: { token: string; email: string }) {
  const [copied, setCopied] = useState(false);
  const link = `${window.location.origin}/invite/${token}`;

  async function copy() {
    await navigator.clipboard.writeText(link);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  }

  return (
    <div role="status" className="mt-4 rounded-lg border border-success/40 bg-success/8 p-3">
      <p className="text-[15px] font-medium text-ink-strong">Convite criado para {email}. Agora mande este link para a pessoa:</p>
      <div className="mt-2 flex items-center gap-2">
        <code className="min-w-0 flex-1 truncate rounded bg-canvas px-2 py-1.5 font-mono text-xs" data-testid="invite-link">
          {link}
        </code>
        <Button type="button" variant="secondary" onClick={copy} aria-label="Copiar link do convite">
          {copied ? <Check className="h-4 w-4 text-success" /> : <Copy className="h-4 w-4" />}
          {copied ? "Copiado" : "Copiar link"}
        </Button>
      </div>
      <p className="mt-2 text-sm text-muted">
        Copie agora: por segurança, o link não aparece de novo. Ele vale por 7 dias e só funciona para {email}.
      </p>
    </div>
  );
}

/**
 * Trocar papel e remover. Confirmação em dois cliques para remover (não
 * tem desfazer). Sem permissão sobre esta pessoa (ex.: ela é Dono e eu sou
 * Admin), mostra só o papel, sem controles.
 */
export function MemberActions({
  organizationId,
  userId,
  name,
  role,
  roles,
}: {
  organizationId: string;
  userId: string;
  name: string;
  role: Role;
  roles: Role[];
}) {
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<string>();
  const [pending, startTransition] = useTransition();

  if (roles.length === 0) {
    return <span className="rounded-full bg-surface-2 px-2.5 py-1 text-sm text-muted">{ROLE_LABEL[role]}</span>;
  }

  function run(action: () => Promise<{ error?: string }>) {
    startTransition(async () => {
      const result = await action();
      setError(result.error);
      if (!result.error) setConfirming(false);
    });
  }

  return (
    <div className="flex flex-wrap items-center gap-2">
      {error ? (
        <span role="alert" className="w-full text-sm text-danger sm:w-auto">
          {error}
        </span>
      ) : null}
      <label className="sr-only" htmlFor={`role-${userId}`}>
        Papel de {name}
      </label>
      <select
        id={`role-${userId}`}
        value={role}
        disabled={pending}
        onChange={(event) => run(() => changeRole(organizationId, userId, event.target.value as Role))}
        className="h-9 rounded-lg border border-line-strong bg-field px-2 text-sm text-ink outline-none focus:border-accent disabled:opacity-60"
      >
        {/* Se o papel atual não estiver entre os que posso dar, ele ainda aparece (só não dá para escolher de novo). */}
        {(roles.includes(role) ? roles : [role, ...roles]).map((item) => (
          <option key={item} value={item} disabled={!roles.includes(item)}>
            {ROLE_LABEL[item]}
          </option>
        ))}
      </select>
      {confirming ? (
        <>
          <Button variant="danger" className="h-9 px-3 text-sm" disabled={pending} onClick={() => run(() => removeMember(organizationId, userId))}>
            {pending ? "Removendo..." : `Remover ${name.split(" ")[0]}`}
          </Button>
          <Button variant="ghost" className="h-9 px-3 text-sm" disabled={pending} onClick={() => setConfirming(false)}>
            Cancelar
          </Button>
        </>
      ) : (
        <Button variant="ghost" className="h-9 px-3 text-sm" onClick={() => setConfirming(true)}>
          Remover
        </Button>
      )}
    </div>
  );
}

export function LeaveButton({ organizationId, myUserId, role }: { organizationId: string; myUserId: string; role: Role }) {
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<string>();
  const [pending, startTransition] = useTransition();

  return (
    <div className="flex flex-wrap items-center gap-2">
      <span className="rounded-full bg-surface-2 px-2.5 py-1 text-sm text-muted">{ROLE_LABEL[role]}</span>
      {error ? (
        <span role="alert" className="w-full text-sm text-danger sm:w-auto">
          {error}
        </span>
      ) : null}
      {confirming ? (
        <>
          <Button
            variant="danger"
            className="h-9 px-3 text-sm"
            disabled={pending}
            onClick={() =>
              startTransition(async () => {
                // Em caso de sucesso a action redireciona; só volta aqui se der erro.
                const result = await leaveOrganization(organizationId, myUserId);
                setError(result?.error);
                setConfirming(false);
              })
            }
          >
            {pending ? "Saindo..." : "Sim, sair da empresa"}
          </Button>
          <Button variant="ghost" className="h-9 px-3 text-sm" disabled={pending} onClick={() => setConfirming(false)}>
            Cancelar
          </Button>
        </>
      ) : (
        <Button variant="ghost" className="h-9 px-3 text-sm" onClick={() => setConfirming(true)}>
          Sair da empresa
        </Button>
      )}
    </div>
  );
}

export function RevokeInvitationButton({ organizationId, invitationId, email }: { organizationId: string; invitationId: string; email: string }) {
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
        aria-label={`Cancelar convite de ${email}`}
        onClick={() =>
          startTransition(async () => {
            const result = await revokeInvitation(organizationId, invitationId);
            setError(result.error);
          })
        }
      >
        {pending ? "Cancelando..." : "Cancelar convite"}
      </Button>
    </div>
  );
}
