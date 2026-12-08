"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { FolderKanban, History, SlidersHorizontal, Users } from "lucide-react";
import { cn } from "@/components/ui";

/**
 * Partes interativas da barra lateral. Precisam do navegador:
 *  - saber a URL atual (usePathname) para destacar o item ativo;
 *  - trocar de organização ao escolher no <select>.
 * Recebem os dados prontos do Server Component pai, por props.
 */

export function OrganizationSwitcher({
  currentId,
  organizations,
}: {
  currentId: string;
  organizations: Array<{ id: string; name: string }>;
}) {
  const router = useRouter();
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor="organization" className="px-2 text-xs font-semibold uppercase tracking-wider text-faint">
        Empresa
      </label>
      <select
        id="organization"
        value={currentId}
        onChange={(event) => router.push(`/o/${event.target.value}/projects`)}
        className="h-10 rounded-lg border border-line-strong bg-field px-2.5 text-sm text-ink outline-none focus:border-accent"
      >
        {organizations.map((organization) => (
          <option key={organization.id} value={organization.id}>
            {organization.name}
          </option>
        ))}
      </select>
    </div>
  );
}

export function NavLinks({ organizationId, canSeeAudit }: { organizationId: string; canSeeAudit: boolean }) {
  const pathname = usePathname();
  const items = [
    { href: `/o/${organizationId}/projects`, label: "Projetos", icon: FolderKanban },
    { href: `/o/${organizationId}/team`, label: "Equipe", icon: Users },
    // Só aparece para quem pode ver: um menu que leva a "sem permissão" é frustração gratuita.
    ...(canSeeAudit ? [{ href: `/o/${organizationId}/audit`, label: "Histórico", icon: History }] : []),
    { href: `/o/${organizationId}/preferences`, label: "Preferências", icon: SlidersHorizontal },
  ];

  return (
    <ul className="flex flex-col gap-1">
      {items.map(({ href, label, icon: Icon }) => {
        const active = pathname === href || pathname.startsWith(`${href}/`);
        return (
          <li key={href}>
            <Link
              href={href}
              aria-current={active ? "page" : undefined}
              className={cn(
                // Item ativo: fundo + barrinha laranja à esquerda (não depende só de cor: tem forma).
                "relative flex h-10 items-center gap-2.5 rounded-lg px-3 text-[15px] transition-colors",
                active
                  ? "bg-surface-2 font-medium text-ink-strong before:absolute before:inset-y-2 before:left-0 before:w-1 before:rounded-full before:bg-accent"
                  : "text-muted hover:bg-surface hover:text-ink",
              )}
            >
              <Icon className={cn("h-4 w-4", active && "text-accent")} />
              {label}
            </Link>
          </li>
        );
      })}
    </ul>
  );
}
