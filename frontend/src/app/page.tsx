import { Suspense } from "react";
import { redirect } from "next/navigation";
import { Card, Logo, Skeleton } from "@/components/ui";
import { getMe } from "@/lib/data";

/**
 * "/" não tem conteúdo próprio: descobre a organização do usuário e manda
 * para os projetos dela. Quando existir seleção de "última organização
 * usada", é aqui que ela entra.
 */
export default function HomePage() {
  return (
    <main className="flex min-h-screen items-center justify-center">
      <Suspense fallback={<Skeleton className="h-6 w-40" />}>
        <RedirectToOrganization />
      </Suspense>
    </main>
  );
}

async function RedirectToOrganization() {
  const me = await getMe();
  const first = me.organizations[0];
  if (first) {
    redirect(`/o/${first.id}/projects`);
  }
  return (
    <Card className="max-w-sm p-6 text-center">
      <Logo className="mb-4" />
      <p className="text-sm text-muted">
        Você ainda não faz parte de nenhuma organização. Peça um convite a um administrador.
      </p>
    </Card>
  );
}
