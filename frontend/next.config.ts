import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  // Cache Components (Next 16): cada parte da página declara se é estática,
  // cacheada ou dinâmica. O que não depende da requisição vai pronto ao
  // navegador; o resto chega em seguida, dentro dos <Suspense>.
  cacheComponents: true,
  partialPrefetching: true,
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
