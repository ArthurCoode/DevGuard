"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { cn } from "@/components/ui";

type Tab = { href: string; label: string; match: "operations" | "settings" };

export function ProjectTabs({ tabs }: { tabs: Tab[] }) {
  const pathname = usePathname();
  // A aba "Operações" também fica ativa na timeline (/operations/{id}).
  const active = pathname.includes("/settings") ? "settings" : "operations";

  return (
    <nav className="mt-5 flex gap-1 border-b border-line" aria-label="Seções do projeto">
      {tabs.map((tab) => (
        <Link
          key={tab.href}
          href={tab.href}
          aria-current={active === tab.match ? "page" : undefined}
          className={cn(
            "-mb-px border-b-2 px-3 py-2 text-sm transition-colors",
            active === tab.match ? "border-accent text-ink" : "border-transparent text-muted hover:text-ink",
          )}
        >
          {tab.label}
        </Link>
      ))}
    </nav>
  );
}
