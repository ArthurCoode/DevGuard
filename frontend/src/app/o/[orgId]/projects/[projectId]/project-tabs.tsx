"use client";

import Link from "next/link";
import { useSelectedLayoutSegment } from "next/navigation";
import { cn } from "@/components/ui";

type Tab = { href: string; label: string; segment: string | null };

/**
 * useSelectedLayoutSegment(): devolve o "pedaço" da URL logo abaixo deste
 * layout. Em /projects/{id} é null; em /projects/{id}/alerts é "alerts";
 * na timeline (/projects/{id}/operations/{op}) é "operations".
 */
export function ProjectTabs({ tabs }: { tabs: Tab[] }) {
  const segment = useSelectedLayoutSegment();
  const current = segment === "operations" ? null : segment;

  return (
    <nav className="mt-5 flex gap-1 overflow-x-auto border-b border-line" aria-label="Seções do projeto">
      {tabs.map((tab) => {
        const active = tab.segment === current;
        return (
          <Link
            key={tab.href}
            href={tab.href}
            aria-current={active ? "page" : undefined}
            className={cn(
              "-mb-px whitespace-nowrap border-b-2 px-3 py-2 text-sm transition-colors",
              active ? "border-accent text-ink" : "border-transparent text-muted hover:text-ink",
            )}
          >
            {tab.label}
          </Link>
        );
      })}
    </nav>
  );
}
