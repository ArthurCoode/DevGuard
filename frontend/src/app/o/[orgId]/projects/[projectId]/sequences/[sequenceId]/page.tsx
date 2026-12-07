import type { Metadata } from "next";
import { Suspense } from "react";
import { Card, Skeleton } from "@/components/ui";
import { getMembership, getSequence } from "@/lib/data";
import { isAtLeast } from "@/lib/types";
import { DeleteSequenceButton } from "../sequence-buttons";
import { SequenceForm } from "../sequence-form";

export const metadata: Metadata = { title: "Editar fluxo esperado" };

export default function EditSequencePage({ params }: PageProps<"/o/[orgId]/projects/[projectId]/sequences/[sequenceId]">) {
  return (
    <div className="max-w-3xl">
      <Suspense fallback={<Skeleton className="h-80" />}>
        <EditSequence params={params} />
      </Suspense>
    </div>
  );
}

async function EditSequence({ params }: { params: Promise<{ orgId: string; projectId: string; sequenceId: string }> }) {
  const { orgId, projectId, sequenceId } = await params;
  const [membership, sequence] = await Promise.all([getMembership(orgId), getSequence(orgId, projectId, sequenceId)]);

  if (!isAtLeast(membership.role, "ADMIN")) {
    return <Card className="p-4 text-sm text-muted">Somente administradores editam fluxos esperados.</Card>;
  }

  return (
    <>
      <h2 className="mb-4 text-base font-semibold">Editar “{sequence.name}”</h2>
      <p className="mb-4 text-xs text-muted">
        Ao salvar, as operações deste projeto são reavaliadas com as novas regras.
      </p>
      {/* key: se a sequência mudar (outra aba salvou), o formulário recomeça com os dados novos. */}
      <SequenceForm key={sequence.updatedAt} organizationId={orgId} projectId={projectId} sequence={sequence} />
      <Card className="mt-10 flex flex-wrap items-center justify-between gap-3 border-danger/30 p-4">
        <div>
          <p className="text-sm font-medium">Zona de perigo</p>
          <p className="text-xs text-muted">Excluir remove só o fluxo. Os eventos e operações continuam guardados.</p>
        </div>
        <DeleteSequenceButton organizationId={orgId} projectId={projectId} sequenceId={sequence.id} />
      </Card>
    </>
  );
}
