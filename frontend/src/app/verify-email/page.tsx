import type { Metadata } from "next";
import { Suspense } from "react";
import { Card, Logo, Skeleton } from "@/components/ui";
import { VerifyEmailForm } from "./verify-form";

export const metadata: Metadata = { title: "Confirmar e-mail", referrer: "no-referrer" };

/**
 * Fora do grupo (auth) de propósito: ela funciona COM ou SEM login (o link
 * costuma ser aberto no celular), e o (auth) manda quem está logado embora.
 */
export default function VerifyEmailPage() {
  return (
    <main className="flex min-h-screen flex-col items-center justify-center px-4 py-12">
      <Logo className="mb-8 text-lg" />
      <Card className="w-full max-w-sm p-6">
        <h1 className="text-lg font-semibold">Confirmar seu e-mail</h1>
        <p className="mb-6 mt-1 text-[15px] text-muted">Falta um clique para a DevGuard saber que este e-mail é seu.</p>
        <Suspense fallback={<Skeleton className="h-11" />}>
          <VerifyEmailForm />
        </Suspense>
      </Card>
    </main>
  );
}
