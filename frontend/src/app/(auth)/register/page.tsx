import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { Card, Skeleton } from "@/components/ui";
import { InviteNotice, NextAwareLink } from "../next-aware-link";
import { RegisterForm } from "./register-form";

export const metadata: Metadata = { title: "Criar conta" };

export default function RegisterPage() {
  return (
    <Card className="p-6">
      <h1 className="text-lg font-semibold">Criar conta</h1>
      <p className="mb-6 mt-1 text-sm text-muted">Você será o dono (OWNER) da nova organização.</p>
      {/* Suspense: o formulário lê ?next= da URL, que só existe na hora do pedido. */}
      <Suspense fallback={<Skeleton className="h-96" />}>
        <div className="mb-4 empty:hidden">
          <InviteNotice />
        </div>
        <RegisterForm />
      </Suspense>
      <p className="mt-6 text-center text-sm text-muted">
        Já tem conta?{" "}
        <Suspense
          fallback={
            <Link href="/login" className="font-medium text-link hover:underline">
              Entrar
            </Link>
          }
        >
          <NextAwareLink href="/login">Entrar</NextAwareLink>
        </Suspense>
      </p>
    </Card>
  );
}
