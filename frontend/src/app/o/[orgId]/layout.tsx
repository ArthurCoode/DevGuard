import { Suspense } from "react";
import Link from "next/link";
import { Logo, Skeleton } from "@/components/ui";
import { OrganizationNav, UserMenu } from "./sidebar";

/**
 * Não é async e não faz await em params: a moldura vai pré-renderizada, e só as partes que dependem
 * da organização esperam, cada uma no seu <Suspense>.
 */
export default function OrganizationLayout({ children, params }: LayoutProps<"/o/[orgId]">) {
  return (
    <div className="flex min-h-screen">
      <aside className="sticky top-0 flex h-screen w-64 shrink-0 flex-col border-r border-line/70 bg-sidebar">
        <Link href="/" className="flex h-16 items-center border-b border-line/70 px-5">
          <Logo className="text-lg" />
        </Link>
        <div className="flex-1 overflow-y-auto p-3">
          <Suspense fallback={<NavSkeleton />}>
            <OrganizationNav params={params} />
          </Suspense>
        </div>
        <div className="border-t border-line/70 p-3">
          <Suspense fallback={<Skeleton className="h-10" />}>
            <UserMenu params={params} />
          </Suspense>
        </div>
      </aside>
      <main className="min-w-0 flex-1 px-6 py-8 lg:px-10">{children}</main>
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
