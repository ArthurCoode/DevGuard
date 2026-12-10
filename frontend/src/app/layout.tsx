import type { Metadata } from "next";
import { GeistMono } from "geist/font/mono";
import { GeistSans } from "geist/font/sans";
import "./globals.css";

/* Fonte pelo pacote "geist": o build não precisa de internet e o navegador não fala com o Google. */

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
