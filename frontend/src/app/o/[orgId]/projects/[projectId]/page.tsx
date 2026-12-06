import Link from "next/link";
import { Suspense } from "react";
import { ArrowLeft, KeyRound } from "lucide-react";
import { Badge, Card, Skeleton } from "@/components/ui";
import { getApiKeys, getMembership, getProject } from "@/lib/data";
import { formatDateTime } from "@/lib/format";
import { isAtLeast } from "@/lib/types";
import { CreateApiKeyForm, RevokeApiKeyButton } from "./api-keys-client";

export default function ProjectPage({ params }: PageProps<"/o/[orgId]/projects/[projectId]">) {
  return (
    <div className="mx-auto max-w-5xl">
      <Suspense fallback={<ProjectSkeleton />}>
        <ProjectContent params={params} />
      </Suspense>
    </div>
  );
}

async function ProjectContent({ params }: { params: Promise<{ orgId: string; projectId: string }> }) {
  const { orgId, projectId } = await params;
  const [membership, project] = await Promise.all([getMembership(orgId), getProject(orgId, projectId)]);
  const canManage = isAtLeast(membership.role, "ADMIN");

  return (
    <>
      <Link href={`/o/${orgId}/projects`} className="mb-4 inline-flex items-center gap-1 text-sm text-muted hover:text-ink">
        <ArrowLeft className="h-4 w-4" /> Projetos
      </Link>
      <h1 className="text-xl font-semibold tracking-tight">{project.name}</h1>
      <p className="mt-1 text-sm text-muted">{project.description || "Sem descrição."}</p>

      <section className="mt-8">
        <h2 className="mb-3 text-sm font-semibold uppercase tracking-wide text-faint">Ambientes</h2>
        <div className="flex flex-wrap gap-2">
          {project.environments.map((environment) => (
            <span key={environment.id} className="rounded-md border border-line bg-surface px-2.5 py-1 font-mono text-xs">
              {environment.slug}
            </span>
          ))}
        </div>
        <p className="mt-2 text-xs text-faint">
          Use o identificador no campo <code className="font-mono text-muted">environment</code> de cada evento.
        </p>
      </section>

      <section className="mt-8">
        <h2 className="mb-3 flex items-center gap-2 text-sm font-semibold uppercase tracking-wide text-faint">
          <KeyRound className="h-4 w-4" /> Chaves de API
        </h2>
        {canManage ? (
          <Suspense fallback={<Skeleton className="h-40" />}>
            <ApiKeys organizationId={orgId} projectId={projectId} />
          </Suspense>
        ) : (
          <Card className="p-4 text-sm text-muted">Somente administradores gerenciam as chaves de API.</Card>
        )}
      </section>
    </>
  );
}

async function ApiKeys({ organizationId, projectId }: { organizationId: string; projectId: string }) {
  const keys = await getApiKeys(organizationId, projectId);
  return (
    <div className="flex flex-col gap-4">
      <CreateApiKeyForm organizationId={organizationId} projectId={projectId} />
      <Card className="overflow-hidden">
        {keys.length === 0 ? (
          <p className="p-4 text-sm text-muted">Nenhuma chave criada.</p>
        ) : (
          <table className="w-full text-sm">
            <thead className="border-b border-line text-left text-xs text-faint">
              <tr>
                <th className="px-4 py-2 font-medium">Nome</th>
                <th className="px-4 py-2 font-medium">Prefixo</th>
                <th className="px-4 py-2 font-medium">Último uso</th>
                <th className="px-4 py-2 font-medium">Status</th>
                <th className="px-4 py-2" />
              </tr>
            </thead>
            <tbody>
              {keys.map((key) => (
                <tr key={key.id} className="border-b border-line last:border-0">
                  <td className="px-4 py-2.5 font-medium">{key.name}</td>
                  <td className="px-4 py-2.5 font-mono text-xs text-muted">{key.prefix}…</td>
                  <td className="px-4 py-2.5 text-muted">{formatDateTime(key.lastUsedAt)}</td>
                  <td className="px-4 py-2.5">
                    {key.revokedAt ? <Badge tone="danger">Revogada</Badge> : <Badge tone="accent">Ativa</Badge>}
                  </td>
                  <td className="px-4 py-2.5 text-right">
                    {key.revokedAt ? null : (
                      <RevokeApiKeyButton organizationId={organizationId} projectId={projectId} keyId={key.id} />
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Card>
    </div>
  );
}

function ProjectSkeleton() {
  return (
    <div className="flex flex-col gap-4">
      <Skeleton className="h-4 w-24" />
      <Skeleton className="h-7 w-64" />
      <Skeleton className="h-4 w-96" />
      <Skeleton className="mt-6 h-40" />
    </div>
  );
}
