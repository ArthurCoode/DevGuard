import type { Metadata } from "next";
import { Suspense } from "react";
import { KeyRound } from "lucide-react";
import { Badge, Card, Skeleton } from "@/components/ui";
import { TERMS } from "@/lib/glossary";
import { getApiKeys, getMembership, getProject } from "@/lib/data";
import { formatDateTime } from "@/lib/format";
import { isAtLeast } from "@/lib/types";
import { CreateApiKeyForm, RevokeApiKeyButton } from "./api-keys-client";

export const metadata: Metadata = { title: "Configurações do projeto" };

/** Ambientes e chaves de API. O nome e as abas vêm do layout do projeto. */
export default function ProjectSettingsPage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/settings">) {
  return (
    <Suspense fallback={<SettingsSkeleton />}>
      <ProjectContent params={params} />
    </Suspense>
  );
}

async function ProjectContent({ params }: { params: Promise<{ orgId: string; projectId: string }> }) {
  const { orgId, projectId } = await params;
  const [membership, project] = await Promise.all([getMembership(orgId), getProject(orgId, projectId)]);
  const canManage = isAtLeast(membership.role, "ADMIN");

  return (
    <>
      <section>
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
          <KeyRound className="h-4 w-4" /> {TERMS.apiKeys.label}
        </h2>
        {canManage ? (
          <Suspense fallback={<Skeleton className="h-40" />}>
            <ApiKeys organizationId={orgId} projectId={projectId} />
          </Suspense>
        ) : (
          <Card className="p-4 text-sm text-muted">Somente administradores gerenciam as chaves de integração.</Card>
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
          <p className="p-4 text-[15px] text-muted">Nenhuma chave criada. Crie uma acima para o seu sistema começar a enviar informações.</p>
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

function SettingsSkeleton() {
  return (
    <div className="flex flex-col gap-4">
      <Skeleton className="h-8 w-80" />
      <Skeleton className="mt-6 h-40" />
    </div>
  );
}
