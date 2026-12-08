import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { Card, Skeleton } from "@/components/ui";
import { InviteNotice, NextAwareLink } from "../next-aware-link";
import { LoginForm } from "./login-form";

export const metadata: Metadata = { title: "Entrar" };

export default function LoginPage() {
  return (
    <Card className="p-6">
      <h1 className="text-lg font-semibold">Entrar</h1>
      <p className="mb-6 mt-1 text-sm text-muted">Acesse o painel da sua organização.</p>
      {/*
        O formulário lê ?next= da URL. A URL só é conhecida na requisição,
        então essa parte fica num <Suspense>: o resto da página vai pronto
        (pré-renderizado) e o formulário "entra" logo em seguida.
      */}
      <Suspense fallback={<Skeleton className="h-56" />}>
        <div className="mb-4 empty:hidden">
          <InviteNotice />
        </div>
        <LoginForm />
      </Suspense>
      <p className="mt-6 text-center text-sm text-muted">
        Ainda não tem conta?{" "}
        <Suspense
          fallback={
            <Link href="/register" className="font-medium text-link hover:underline">
              Criar conta
            </Link>
          }
        >
          <NextAwareLink href="/register">Criar conta</NextAwareLink>
        </Suspense>
      </p>
    </Card>
  );
}
