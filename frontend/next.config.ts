import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  // Só no Docker (NEXT_OUTPUT=standalone): servidor enxuto em .next/standalone. No dia a dia, build normal.
  output: process.env.NEXT_OUTPUT === "standalone" ? "standalone" : undefined,
  // Cache Components (Next 16): cada parte da página declara se é estática,
  // cacheada ou dinâmica. O que não depende da requisição vai pronto ao
  // navegador; o resto chega em seguida, dentro dos <Suspense>.
  cacheComponents: true,
  partialPrefetching: true,
  experimental: {
    // Upload de CSV passa por uma Server Action, cujo limite padrão é 1 MB.
    // A API aceita até 10 MB; 11 MB aqui cobre o arquivo + os outros campos.
    serverActions: { bodySizeLimit: "11mb" },
  },
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
  async redirects() {
    // /o/{id} sozinho não tem página: vai direto para os projetos.
    return [{ source: "/o/:orgId", destination: "/o/:orgId/projects", permanent: false }];
  },
};

export default nextConfig;
