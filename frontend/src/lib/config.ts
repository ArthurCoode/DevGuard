/**
 * URL da API Spring Boot. Sem o prefixo NEXT_PUBLIC_, a variável só existe no
 * servidor do Next: o navegador nunca fala direto com a API (padrão BFF).
 */
export const API_URL = (process.env.DEVGUARD_API_URL ?? "http://localhost:8090").replace(/\/$/, "");
