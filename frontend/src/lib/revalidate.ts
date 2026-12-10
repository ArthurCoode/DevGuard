import "server-only";

import { revalidatePath } from "next/cache";

/**
 * Várias telas mudam juntas, e as outras abas já foram pré-carregadas pelos <Link> (prefetch):
 * refresh() atualizaria só a página atual. revalidatePath(..., "layout") invalida tudo abaixo do layout.
 */
export function revalidateIntegrity(organizationId: string, projectId: string) {
  // Layout do projeto, não só o da integridade: o guia de primeiros passos também muda.
  revalidatePath(`/o/${organizationId}/projects/${projectId}`, "layout");
}
