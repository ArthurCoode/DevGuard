import type { Metadata } from "next";
import { Suspense } from "react";
import { Card, Skeleton } from "@/components/ui";
import { getMembership } from "@/lib/data";
import { isAtLeast } from "@/lib/types";
import { SequenceForm } from "../sequence-form";

export const metadata: Metadata = { title: "Nova sequência" };

export default function NewSequencePage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/sequences/new">) {
  return (
    <div className="max-w-3xl">
      <h2 className="mb-4 text-base font-semibold">Nova sequência</h2>
      <Suspense fallback={<Skeleton className="h-80" />}>
        <NewSequence params={params} />
      </Suspense>
    </div>
  );
}

async function NewSequence({ params }: { params: Promise<{ orgId: string; projectId: string }> }) {
  const { orgId, projectId } = await params;
  const membership = await getMembership(orgId);
  if (!isAtLeast(membership.role, "ADMIN")) {
    return <Card className="p-4 text-sm text-muted">Somente administradores criam sequências.</Card>;
  }
  return <SequenceForm organizationId={orgId} projectId={projectId} />;
}
