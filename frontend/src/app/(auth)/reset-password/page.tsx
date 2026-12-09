import type { Metadata } from "next";
import { Suspense } from "react";
import { Card, Skeleton } from "@/components/ui";
import { ResetPasswordForm } from "./reset-form";

// O token está no endereço: no-referrer impede que ele vaze para outro site pelo cabeçalho Referer.
export const metadata: Metadata = { title: "Nova senha", referrer: "no-referrer" };

export default function ResetPasswordPage() {
  return (
    <Card className="p-6">
      <h1 className="text-lg font-semibold">Escolha uma senha nova</h1>
      <p className="mb-6 mt-1 text-[15px] text-muted">
        Depois de salvar, todos os aparelhos conectados à sua conta saem, e você entra de novo com a senha nova.
      </p>
      {/* O formulário lê o ?token= do endereço, que só existe na hora do pedido. */}
      <Suspense fallback={<Skeleton className="h-56" />}>
        <ResetPasswordForm />
      </Suspense>
    </Card>
  );
}
