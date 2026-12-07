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

export async function UserMenu() {
  const me = await getMe();
  return (
    <div className="flex items-center gap-2">
      <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-accent/15 text-xs font-bold text-link">
        {initials(me.name)}
      </div>
      <div className="min-w-0 flex-1">
        <p className="truncate text-sm font-medium">{me.name}</p>
        <p className="truncate text-xs text-faint">{me.email}</p>
      </div>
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
