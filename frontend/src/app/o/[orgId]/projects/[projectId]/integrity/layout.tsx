import { Suspense } from "react";
import { Skeleton } from "@/components/ui";
import { TERMS } from "@/lib/glossary";
import { IntegrityNav } from "./integrity-nav";

/**
 * Não é async: ler params aqui, fora de um <Suspense>, impediria o Next de pré-renderizar a página
 * (o build acusa). Quem lê params é o <Nav>, dentro do próprio Suspense.
 */
export default function IntegrityLayout({ children, params }: LayoutProps<"/o/[orgId]/projects/[projectId]/integrity">) {
  return (
    <div className="flex flex-col gap-5">
      <Suspense fallback={<Skeleton className="h-8 w-80" />}>
        <Nav params={params} />
      </Suspense>
      {children}
    </div>
  );
}

async function Nav({ params }: { params: Promise<{ orgId: string; projectId: string }> }) {
  const { orgId, projectId } = await params;
  const base = `/o/${orgId}/projects/${projectId}/integrity`;
  return (
    <IntegrityNav
      links={[
        { href: base, label: TERMS.divergences.label, segments: [null, "divergences"] },
        { href: `${base}/rules`, label: TERMS.rules.label, segments: ["rules"] },
        { href: `${base}/sources`, label: TERMS.sources.label, segments: ["sources"] },
      ]}
    />
  );
}
