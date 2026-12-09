import type { Metadata } from "next";
import Link from "next/link";
import { Card } from "@/components/ui";
import { ForgotPasswordForm } from "./forgot-form";

export const metadata: Metadata = { title: "Esqueci minha senha" };

export default function ForgotPasswordPage() {
  return (
    <Card className="p-6">
      <h1 className="text-lg font-semibold">Esqueci minha senha</h1>
      <p className="mb-6 mt-1 text-[15px] text-muted">
        Digite o e-mail da sua conta. Vamos mandar um link para você escolher uma senha nova.
      </p>
      <ForgotPasswordForm />
      <p className="mt-6 text-center text-sm text-muted">
        Lembrou?{" "}
        <Link href="/login" className="font-medium text-link hover:underline">
          Voltar para o login
        </Link>
      </p>
    </Card>
  );
}
