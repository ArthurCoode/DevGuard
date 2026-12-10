"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import type { ReactNode } from "react";

/** Leva o ?next= junto: sem isso, quem chegou por um convite perderia o destino ao trocar entre Entrar e Criar conta. */
export function NextAwareLink({ href, children }: { href: string; children: ReactNode }) {
  const next = useSearchParams().get("next");
  const target = next && next.startsWith("/") && !next.startsWith("//") ? `${href}?next=${encodeURIComponent(next)}` : href;
  return (
    <Link href={target} className="font-medium text-link hover:underline">
      {children}
    </Link>
  );
}

export function InviteNotice() {
  const params = useSearchParams();
  const next = params.get("next");
  if (params.get("conta") === "excluida") {
    return (
      <p role="status" className="rounded-lg border border-line bg-surface-2 p-3 text-sm text-ink">
        Sua conta foi excluída, junto com os seus dados pessoais. Obrigado por ter usado a DevGuard.
      </p>
    );
  }
  if (!next?.startsWith("/invite/")) return null;
  return (
    <p className="rounded-lg border border-info/30 bg-info/8 p-3 text-sm text-ink">
      Você recebeu um convite. Use o <strong>mesmo e-mail</strong> para o qual o convite foi enviado — depois disso,
      é só confirmar a entrada na empresa.
    </p>
  );
}
