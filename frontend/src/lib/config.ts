/** Sem NEXT_PUBLIC_: só existe no servidor do Next; o navegador nunca fala direto com a API. */
export const API_URL = (process.env.DEVGUARD_API_URL ?? "http://localhost:8090").replace(/\/$/, "");
