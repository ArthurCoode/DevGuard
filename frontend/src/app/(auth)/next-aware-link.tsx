"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import type { ReactNode } from "react";

/**
 * Link entre "Entrar" e "Criar conta" que LEVA JUNTO o ?next=.
 * Sem isso, quem chegou por um convite (/login?next=/invite/...) clicaria em
 * "Criar conta", perderia o destino e cairia no painel sem aceitar o convite.
 */
export function NextAwareLink({ href, children }: { href: string; children: ReactNode }) {
  const next = useSearchParams().get("next");
  const target = next && next.startsWith("/") && !next.startsWith("//") ? `${href}?next=${encodeURIComponent(next)}` : href;
  return (
    <Link href={target} className="font-medium text-link hover:underline">
      {children}
    </Link>
  );
}

/** Aviso para quem chegou pelo link de um convite. */
export function InviteNotice() {
  const next = useSearchParams().get("next");
  if (!next?.startsWith("/invite/")) return null;
  return (
    <p className="rounded-lg border border-info/30 bg-info/8 p-3 text-sm text-ink">
      Você recebeu um convite. Use o <strong>mesmo e-mail</strong> para o qual o convite foi enviado — depois disso,
      é só confirmar a entrada na empresa.
    </p>
  );
}
