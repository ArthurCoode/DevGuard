"use client";

import Link from "next/link";
import { useSelectedLayoutSegment } from "next/navigation";
import { cn } from "@/components/ui";

type NavLink = { href: string; label: string; segments: Array<string | null> };

/** Botões "pílula" (e não abas sublinhadas) para não competir com as abas do projeto logo acima. */
export function IntegrityNav({ links }: { links: NavLink[] }) {
  const segment = useSelectedLayoutSegment();
  return (
    <nav className="flex gap-1" aria-label="Integridade de dados">
      {links.map((link) => {
        const active = link.segments.includes(segment);
        return (
          <Link
            key={link.href}
            href={link.href}
            aria-current={active ? "page" : undefined}
            className={cn(
              "rounded-full border px-3 py-1 text-sm transition-colors",
              active ? "border-accent/50 bg-accent/10 text-ink" : "border-line text-muted hover:text-ink",
            )}
          >
            {link.label}
          </Link>
        );
      })}
    </nav>
  );
}
