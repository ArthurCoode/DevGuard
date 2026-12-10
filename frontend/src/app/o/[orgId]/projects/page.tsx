import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { ChevronRight, FolderKanban } from "lucide-react";
import { PlanUsage } from "@/components/plan-usage";
import { EmptyState, PageHeader, Skeleton } from "@/components/ui";
import { getMembership, getProjects } from "@/lib/data";
import { formatDateTime } from "@/lib/format";
import { isAtLeast } from "@/lib/types";
import { CreateProjectForm } from "./create-project-form";

export const metadata: Metadata = { title: "Projetos" };

export default function ProjectsPage({ params }: PageProps<"/o/[orgId]/projects">) {
  return (
    <div className="mx-auto max-w-5xl">
      <PageHeader title="Projetos" description="Um projeto é um sistema seu que a DevGuard acompanha (ex.: sua loja virtual). Dentro dele ficam as operações, os problemas e as conferências." />
      <Suspense fallback={<ProjectsSkeleton />}>
        <ProjectsContent params={params} />
      </Suspense>
    </div>
  );
}

async function ProjectsContent({ params }: { params: Promise<{ orgId: string }> }) {
  const { orgId } = await params;
  const [membership, projects] = await Promise.all([getMembership(orgId), getProjects(orgId)]);
  const canManage = isAtLeast(membership.role, "ADMIN");

  return (
    <div className="flex flex-col gap-6">
      {canManage ? <CreateProjectForm organizationId={orgId} /> : null}
      <PlanUsage organizationId={orgId} show="projects" />

      {projects.length === 0 ? (
        <EmptyState icon={<FolderKanban />} title="Você ainda não tem projetos">
          {canManage
            ? "Use o formulário acima: dê um nome ao sistema que quer acompanhar, como \"Loja virtual\". Leva menos de um minuto."
            : "Peça a um administrador da empresa para criar o primeiro projeto."}
        </EmptyState>
      ) : (
        <ul className="grid gap-3 sm:grid-cols-2">
          {projects.map((project) => (
            <li key={project.id}>
              <Link
                href={`/o/${orgId}/projects/${project.id}`}
                className="group flex h-full flex-col rounded-lg border border-line bg-surface p-4 transition-colors hover:border-line-strong"
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="truncate font-medium">{project.name}</span>
                  <ChevronRight className="h-4 w-4 shrink-0 text-faint transition-transform group-hover:translate-x-0.5" />
                </div>
                <p className="mt-1 line-clamp-2 min-h-10 text-sm text-muted">{project.description || "Sem descrição."}</p>
                <div className="mt-3 flex items-center justify-between text-xs text-faint">
                  <span>
                    {project.environments.length} {project.environments.length === 1 ? "ambiente" : "ambientes"}
                  </span>
                  <span>Criado em {formatDateTime(project.createdAt)}</span>
                </div>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function ProjectsSkeleton() {
  return (
    <div className="grid gap-3 sm:grid-cols-2">
      {[0, 1, 2, 3].map((index) => (
        <Skeleton key={index} className="h-32" />
      ))}
    </div>
  );
}
