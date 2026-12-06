import type { Metadata } from "next";
import { GeistMono } from "geist/font/mono";
import { GeistSans } from "geist/font/sans";
import "./globals.css";

/*
 * Fonte Geist pelo pacote npm "geist" (os arquivos vêm no node_modules).
 * Diferente do next/font/google, o build não precisa acessar a internet,
 * e o navegador também não fala com o Google: tudo é servido pelo nosso domínio.
 */

export const metadata: Metadata = {
  title: { default: "DevGuard", template: "%s · DevGuard" },
  description: "Confiabilidade de software: eventos, operações e integridade de dados em um só lugar.",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="pt-BR" className={`${GeistSans.variable} ${GeistMono.variable} h-full antialiased`}>
      <body className="min-h-full font-sans">{children}</body>
    </html>
  );
}
