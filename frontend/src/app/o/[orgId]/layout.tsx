import { Suspense } from "react";
import Link from "next/link";
import { Logo, Skeleton } from "@/components/ui";
import { OrganizationNav, UserMenu } from "./sidebar";

/**
 * Layout do painel (tudo dentro de /o/[orgId]/...).
 *
 * Repare que ele NÃO é async e NÃO faz await em params. O id da organização
 * só existe na hora da requisição; se o layout esperasse por ele, a moldura
 * inteira (barra lateral, logo) esperaria junto. Assim, a moldura vai pronta
 * e só as partes que dependem de dados aparecem logo depois, cada uma no seu
 * <Suspense>. É o padrão "empurre o acesso dinâmico para baixo" do Next 16.
 */
export default function OrganizationLayout({ children, params }: LayoutProps<"/o/[orgId]">) {
  return (
    <div className="flex min-h-screen">
      <aside className="sticky top-0 flex h-screen w-60 shrink-0 flex-col border-r border-line bg-surface">
        <Link href="/" className="flex h-14 items-center border-b border-line px-4">
          <Logo />
        </Link>
        <div className="flex-1 overflow-y-auto p-3">
          <Suspense fallback={<NavSkeleton />}>
            <OrganizationNav params={params} />
          </Suspense>
        </div>
        <div className="border-t border-line p-3">
          <Suspense fallback={<Skeleton className="h-10" />}>
            <UserMenu />
          </Suspense>
        </div>
      </aside>
      <main className="min-w-0 flex-1 px-8 py-8">{children}</main>
    </div>
  );
}

function NavSkeleton() {
  return (
    <div className="flex flex-col gap-2">
      <Skeleton className="h-9" />
      <Skeleton className="mt-4 h-8" />
      <Skeleton className="h-8" />
    </div>
  );
}
