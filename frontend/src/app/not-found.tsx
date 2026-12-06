import Link from "next/link";
import { Logo } from "@/components/ui";

export default function NotFound() {
  return (
    <main className="flex min-h-screen flex-col items-center justify-center gap-3 px-4 text-center">
      <Logo className="mb-4" />
      <h1 className="text-lg font-semibold">Página não encontrada</h1>
      <p className="max-w-sm text-sm text-muted">
        O endereço não existe ou você não tem acesso a ele nesta organização.
      </p>
      <Link href="/" className="mt-2 text-sm font-medium text-accent hover:underline">
        Voltar ao início
      </Link>
    </main>
  );
}
