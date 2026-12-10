import { api } from "@/lib/api";

/**
 * Baixa os dados pessoais (LGPD, art. 18). Um route handler, não uma Server Action: a resposta é um arquivo.
 * O proxy.ts já exige login nesta rota; o token vai pelo cookie httpOnly, como em qualquer chamada do BFF.
 */
export async function GET() {
  const data = await api<unknown>("/api/me/export");
  const day = new Date().toISOString().slice(0, 10);
  return new Response(JSON.stringify(data, null, 2), {
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Content-Disposition": `attachment; filename="devguard-meus-dados-${day}.json"`,
      "Cache-Control": "no-store",
    },
  });
}
