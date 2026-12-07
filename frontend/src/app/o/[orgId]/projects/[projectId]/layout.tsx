import Link from "next/link";
import { Suspense } from "react";
import { ArrowLeft } from "lucide-react";
import { Skeleton } from "@/components/ui";
import { getProject } from "@/lib/data";
import { ProjectTabs } from "./project-tabs";

/**
 * Moldura de um projeto: voltar, nome e abas. As abas trocam só o conteúdo
 * abaixo — o layout fica montado (não pisca, não refaz requisição do nome).
 */
export default function ProjectLayout({ children, params }: LayoutProps<"/o/[orgId]/projects/[projectId]">) {
  return (
    <div className="mx-auto max-w-6xl">
      <Suspense fallback={<HeaderSkeleton />}>
        <ProjectHeader params={params} />
      </Suspense>
      <div className="mt-6">{children}</div>
    </div>
  );
}

async function ProjectHeader({ params }: { params: Promise<{ orgId: string; projectId: string }> }) {
  const { orgId, projectId } = await params;
  const project = await getProject(orgId, projectId);
  const base = `/o/${orgId}/projects/${projectId}`;

  return (
    <header>
      <Link href={`/o/${orgId}/projects`} className="mb-3 inline-flex items-center gap-1 text-sm text-muted hover:text-ink">
        <ArrowLeft className="h-4 w-4" /> Projetos
      </Link>
      <h1 className="text-xl font-semibold tracking-tight">{project.name}</h1>
      {project.description ? <p className="mt-1 text-sm text-muted">{project.description}</p> : null}
      <ProjectTabs
        tabs={[
          { href: base, label: "Operações", segment: null },
          // Incidentes logo depois de Operações: é a "visão de crise" do projeto.
          { href: `${base}/incidents`, label: "Incidentes", segment: "incidents" },
          { href: `${base}/alerts`, label: "Alertas", segment: "alerts" },
          { href: `${base}/sequences`, label: "Sequências", segment: "sequences" },
          { href: `${base}/integrity`, label: "Integridade de dados", segment: "integrity" },
          { href: `${base}/settings`, label: "Configurações", segment: "settings" },
        ]}
      />
    </header>
  );
}

function HeaderSkeleton() {
  return (
    <div className="flex flex-col gap-3">
      <Skeleton className="h-4 w-24" />
      <Skeleton className="h-7 w-64" />
      <Skeleton className="mt-3 h-9 w-72" />
    </div>
  );
}
