import { Logo } from "@/components/ui";

/**
 * (auth) entre parênteses é um "route group": organiza as pastas e permite
 * um layout próprio para login/cadastro, SEM aparecer na URL (/login, e não /auth/login).
 */
export default function AuthLayout({ children }: LayoutProps<"/">) {
  return (
    <main className="flex min-h-screen flex-col items-center justify-center px-4 py-12">
      <Logo className="mb-8 text-lg" />
      <div className="w-full max-w-sm">{children}</div>
      <p className="mt-10 max-w-sm text-center text-xs text-faint">
        Relacione código, eventos e dados para descobrir por que algo quebrou — antes do cliente.
      </p>
    </main>
  );
}
