import type { Metadata } from "next";
import { Suspense } from "react";
import { logout } from "@/app/(auth)/actions";
import { Card, Logo, Skeleton } from "@/components/ui";
import { getMe } from "@/lib/data";
import { AcceptInvitationForm } from "./accept-form";

/*
 * referrer "no-referrer": o token do convite está no ENDEREÇO desta página.
 * Se ela tivesse um link para outro site, o navegador poderia mandar o
 * endereço completo no cabeçalho Referer. Com no-referrer, não manda nada.
 */
export const metadata: Metadata = { title: "Convite", referrer: "no-referrer" };

/**
 * Página do convite. Para chegar aqui a pessoa precisa estar logada (o proxy
 * manda para /login?next=/invite/... e o login traz de volta). Aqui ela vê
 * com qual conta está e confirma.
 */
export default function InvitePage({ params }: PageProps<"/invite/[token]">) {
  return (
    <main className="flex min-h-screen flex-col items-center justify-center px-4 py-12">
      <Logo className="mb-8 text-lg" />
      <Card className="w-full max-w-md p-6">
        <h1 className="text-xl font-semibold">Você recebeu um convite</h1>
        <p className="mt-1 text-[15px] text-muted">Alguém da equipe chamou você para usar a DevGuard junto com a empresa.</p>
        <Suspense fallback={<Skeleton className="mt-6 h-32" />}>
          <InviteBody params={params} />
        </Suspense>
      </Card>
    </main>
  );
}

async function InviteBody({ params }: { params: Promise<{ token: string }> }) {
  const [{ token }, me] = await Promise.all([params, getMe()]);
  return (
    <div className="mt-6 flex flex-col gap-4">
      <div className="rounded-lg bg-canvas p-3 text-[15px]">
        <p className="text-muted">Você vai entrar como</p>
        <p className="font-medium text-ink-strong">{me.name}</p>
        <p className="text-sm text-muted">{me.email}</p>
      </div>
      <p className="text-sm text-muted">O convite só funciona se foi enviado para este e-mail.</p>
      <AcceptInvitationForm token={token} />
      <form action={logout} className="text-center">
        <input type="hidden" name="next" value={`/invite/${token}`} />
        <button type="submit" className="text-sm text-muted underline-offset-2 hover:text-ink hover:underline">
          Não é você? Entrar com outra conta
        </button>
      </form>
    </div>
  );
}
