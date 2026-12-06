import type { Metadata } from "next";
import Link from "next/link";
import { Card } from "@/components/ui";
import { RegisterForm } from "./register-form";

export const metadata: Metadata = { title: "Criar conta" };

export default function RegisterPage() {
  return (
    <Card className="p-6">
      <h1 className="text-lg font-semibold">Criar conta</h1>
      <p className="mb-6 mt-1 text-sm text-muted">Você será o dono (OWNER) da nova organização.</p>
      <RegisterForm />
      <p className="mt-6 text-center text-sm text-muted">
        Já tem conta?{" "}
        <Link href="/login" className="font-medium text-accent hover:underline">
          Entrar
        </Link>
      </p>
    </Card>
  );
}
