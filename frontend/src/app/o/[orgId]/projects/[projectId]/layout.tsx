import Link from "next/link";
import { Suspense } from "react";
import { ArrowLeft } from "lucide-react";
import { Checklist } from "@/components/checklist";
import { PageHelp } from "@/components/help";
import { Skeleton } from "@/components/ui";
import { getMembership, getProject } from "@/lib/data";
import { getOnboarding } from "@/lib/onboarding";
import { isAtLeast } from "@/lib/types";
import { TERMS, technicalHint, type TermKey } from "@/lib/glossary";
import { ProjectTabs, type TabIcon } from "./project-tabs";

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
      {/* Suspense próprio: o guia faz 8 leituras; o cabeçalho e a página não esperam por ele. */}
      <div className="mt-6 empty:hidden">
        <Suspense>
          <GettingStarted params={params} />
        </Suspense>
      </div>
      {/*
        empty:hidden: antes de o navegador assumir, a ajuda ainda não existe e a div não ocupa espaço.
        Suspense: o endereço (usePathname) de uma rota com [projectId] só existe na hora do pedido,
        então o Next exige uma fronteira de Suspense em volta para poder pré-montar o resto.
      */}
      <div className="mt-6 empty:hidden">
        <Suspense>
          <PageHelp />
        </Suspense>
      </div>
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
      <h1 className="text-2xl font-semibold tracking-tight">{project.name}</h1>
      {project.description ? <p className="mt-1.5 text-[15px] text-muted">{project.description}</p> : null}
      <ProjectTabs
        tabs={(
          [
            ["operations", "", null],
            // Problemas logo depois de Operações: é a "visão de crise" do projeto.
            ["incidents", "/incidents", "incidents"],
            ["alerts", "/alerts", "alerts"],
            ["sequences", "/sequences", "sequences"],
            ["integrity", "/integrity", "integrity"],
            ["settings", "/settings", "settings"],
          ] as Array<[TermKey & TabIcon, string, string | null]>
        ).map(([key, path, segment]) => ({
          href: base + path,
          label: TERMS[key].label,
          segment,
          icon: key,
          hint: technicalHint(key) ?? TERMS[key].short,
        }))}
      />
    </header>
  );
}

/**
 * Guia de primeiros passos: só para quem configura (ADMIN e DONO) — quem só
 * consulta não pode criar chave nem regra, então o guia seria só frustração.
 * Some sozinho quando todos os passos estão feitos.
 */
async function GettingStarted({ params }: { params: Promise<{ orgId: string; projectId: string }> }) {
  const { orgId, projectId } = await params;
  const membership = await getMembership(orgId);
  if (!isAtLeast(membership.role, "ADMIN")) return null;

  const steps = await getOnboarding(orgId, projectId);
  if (steps.every((step) => step.done)) return null;
  return <Checklist projectId={projectId} steps={steps} />;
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
