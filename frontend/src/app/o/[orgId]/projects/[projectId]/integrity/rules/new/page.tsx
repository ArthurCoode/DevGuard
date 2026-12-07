import type { Metadata } from "next";
import { Suspense } from "react";
import { Skeleton } from "@/components/ui";
import { getDataSources } from "@/lib/data";
import { RuleForm } from "../rule-form";

export const metadata: Metadata = { title: "Nova regra de conferência" };

export default function NewRulePage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/integrity/rules/new">) {
  return (
    <div className="mx-auto max-w-4xl">
      <h2 className="mb-4 text-xl font-semibold">Nova regra de conferência</h2>
      <Suspense fallback={<Skeleton className="h-96" />}>
        <NewRule params={params} />
      </Suspense>
    </div>
  );
}

async function NewRule({ params }: { params: Promise<{ orgId: string; projectId: string }> }) {
  const { orgId, projectId } = await params;
  const sources = await getDataSources(orgId, projectId);
  return (
    <RuleForm
      organizationId={orgId}
      projectId={projectId}
      sources={sources.map((s) => ({ id: s.id, name: s.name, type: s.type, columns: s.csv?.columns ?? null }))}
    />
  );
}
