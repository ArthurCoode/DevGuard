import "server-only";

import { revalidatePath } from "next/cache";

/**
 * Depois de uma mudança na integridade de dados (executar regra, mudar status,
 * importar CSV...), VÁRIAS telas mudam juntas: a central, o resumo, a lista
 * de regras, a regra.
 *
 * Por que não refresh()? Ele atualiza só a página ATUAL. As outras abas já
 * foram pré-carregadas pelos <Link> (prefetch) e seriam mostradas com os
 * dados de antes — o usuário executa a regra, clica em "Divergências" e vê 0.
 *
 * revalidatePath(..., "layout") invalida o layout da integridade e TODAS as
 * páginas abaixo dele, e limpa essas rotas do cache do roteador no navegador.
 */
export function revalidateIntegrity(organizationId: string, projectId: string) {
  // Layout do PROJETO (e não só o da integridade): o guia de primeiros passos
  // mora lá em cima e também muda ("cadastrar uma conexão" vira feito).
  revalidatePath(`/o/${organizationId}/projects/${projectId}`, "layout");
}
