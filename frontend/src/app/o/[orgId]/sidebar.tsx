import Link from "next/link";
import { LogOut } from "lucide-react";
import { logout } from "@/app/(auth)/actions";
import { getMe, getMembership } from "@/lib/data";
import { ROLE_LABEL } from "@/lib/format";
import { isAtLeast } from "@/lib/types";
import { NavLinks, OrganizationSwitcher } from "./sidebar-client";

/** Seletor de organização + menu. Server Component: busca os dados e entrega prontos. */
export async function OrganizationNav({ params }: { params: Promise<{ orgId: string }> }) {
  const { orgId } = await params;
  const [me, membership] = await Promise.all([getMe(), getMembership(orgId)]);

  return (
    <nav className="flex flex-col gap-4" aria-label="Navegação principal">
      <OrganizationSwitcher
        currentId={membership.id}
        organizations={me.organizations.map(({ id, name }) => ({ id, name }))}
      />
      <NavLinks organizationId={membership.id} canSeeAudit={isAtLeast(membership.role, "ADMIN")} />
      <p className="px-3 text-xs text-faint">Seu papel: {ROLE_LABEL[membership.role]}</p>
    </nav>
  );
}

export async function UserMenu({ params }: { params: Promise<{ orgId: string }> }) {
  const [{ orgId }, me] = await Promise.all([params, getMe()]);
  return (
    <div className="flex items-center gap-2">
      {/* Clicar no próprio nome leva para "Minha conta": é onde as pessoas procuram. */}
      <Link
        href={`/o/${orgId}/account`}
        title="Minha conta"
        className="flex min-w-0 flex-1 items-center gap-2 rounded-lg p-1 -m-1 hover:bg-surface-2"
      >
        <span className="relative flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-accent/15 text-xs font-bold text-link">
          {initials(me.name)}
          {me.emailVerified ? null : (
            // Pontinho amarelo: há algo para fazer na conta (confirmar o e-mail).
            <span className="absolute -right-0.5 -top-0.5 h-2.5 w-2.5 rounded-full border-2 border-sidebar bg-warning" aria-hidden="true" />
          )}
        </span>
        <span className="min-w-0 flex-1">
          <span className="block truncate text-sm font-medium">{me.name}</span>
          <span className="block truncate text-xs text-faint">{me.emailVerified ? me.email : "Confirme seu e-mail"}</span>
        </span>
      </Link>
      {/* Um <form> com Server Action: o logout funciona até sem JavaScript. */}
      <form action={logout}>
        <button
          type="submit"
          title="Sair"
          aria-label="Sair"
          className="rounded-md p-1.5 text-muted transition-colors hover:bg-surface-2 hover:text-ink"
        >
          <LogOut className="h-4 w-4" />
        </button>
      </form>
    </div>
  );
}

function initials(name: string): string {
  const parts = name.trim().split(/\s+/);
  return ((parts[0]?.[0] ?? "") + (parts.length > 1 ? parts[parts.length - 1][0] : "")).toUpperCase();
}
