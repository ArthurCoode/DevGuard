import Link from "next/link";
import { Logo } from "@/components/ui";

export default function LegalLayout({ children }: LayoutProps<"/">) {
  return (
    <main className="mx-auto flex min-h-screen max-w-3xl flex-col px-5 py-10">
      <Link href="/" className="mb-8 self-start">
        <Logo className="text-lg" />
      </Link>
      <div
        role="note"
        className="mb-8 rounded-lg border border-warning/40 bg-warning/10 p-4 text-sm text-ink"
      >
        <strong>Modelo em revisão.</strong> Este texto descreve como a DevGuard funciona hoje, mas ainda precisa ser revisado
        por um advogado antes do uso comercial. Os campos entre colchetes serão preenchidos com os dados da empresa.
      </div>
      <article className="legal flex flex-col gap-4 text-[15px] leading-relaxed text-ink [&_h1]:text-2xl [&_h1]:font-semibold [&_h2]:mt-4 [&_h2]:text-lg [&_h2]:font-semibold [&_li]:ml-5 [&_li]:list-disc [&_p]:text-muted [&_li]:text-muted">
        {children}
      </article>
      <footer className="mt-12 flex gap-4 border-t border-line pt-6 text-sm text-faint">
        <Link href="/termos" className="hover:text-ink">
          Termos de Uso
        </Link>
        <Link href="/privacidade" className="hover:text-ink">
          Política de Privacidade
        </Link>
        <Link href="/login" className="ml-auto hover:text-ink">
          Entrar
        </Link>
      </footer>
    </main>
  );
}
