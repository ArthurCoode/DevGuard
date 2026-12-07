"use client";

import Link from "next/link";
import { useSelectedLayoutSegment } from "next/navigation";
import { Activity, Bell, Database, GitBranch, Settings, Siren, type LucideIcon } from "lucide-react";
import { cn } from "@/components/ui";

/**
 * Ícone por NOME (string), e não o componente em si: o Server Component que
 * monta as abas não pode passar uma função (o componente do ícone) para um
 * Client Component — props entre os dois precisam ser serializáveis (JSON).
 */
const ICONS = {
  operations: Activity,
  incidents: Siren,
  alerts: Bell,
  sequences: GitBranch,
  integrity: Database,
  settings: Settings,
} satisfies Record<string, LucideIcon>;

export type TabIcon = keyof typeof ICONS;
type Tab = { href: string; label: string; segment: string | null; icon: TabIcon; hint?: string };

/**
 * useSelectedLayoutSegment(): devolve o "pedaço" da URL logo abaixo deste
 * layout. Em /projects/{id} é null; em /projects/{id}/alerts é "alerts";
 * na timeline (/projects/{id}/operations/{op}) é "operations".
 */
export function ProjectTabs({ tabs }: { tabs: Tab[] }) {
  const segment = useSelectedLayoutSegment();
  const current = segment === "operations" ? null : segment;

  return (
    <nav className="mt-6 flex gap-1 overflow-x-auto border-b border-line" aria-label="Seções do projeto">
      {tabs.map((tab) => {
        const active = tab.segment === current;
        const Icon = ICONS[tab.icon];
        return (
          <Link
            key={tab.href}
            href={tab.href}
            title={tab.hint}
            aria-current={active ? "page" : undefined}
            className={cn(
              "-mb-px inline-flex items-center gap-2 whitespace-nowrap border-b-2 px-3.5 py-2.5 text-[15px] transition-colors",
              active ? "border-accent font-medium text-ink-strong" : "border-transparent text-muted hover:text-ink",
            )}
          >
            <Icon className={cn("h-4 w-4", active ? "text-accent" : "text-faint")} aria-hidden="true" />
            {tab.label}
          </Link>
        );
      })}
    </nav>
  );
}
