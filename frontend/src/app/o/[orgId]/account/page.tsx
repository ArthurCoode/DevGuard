import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { BadgeCheck, Laptop, MailWarning, Smartphone } from "lucide-react";
import { logout } from "@/app/(auth)/actions";
import { Card, PageHeader, Skeleton } from "@/components/ui";
import { getMe, getRequestTime, getSessions } from "@/lib/data";
import { formatRelative } from "@/lib/format";
import { ActionButton, RevokeSessionButton } from "./account-client";
import { DeleteAccount } from "./delete-account";

export const metadata: Metadata = { title: "Minha conta" };

export default function AccountPage() {
  return (
    <div className="mx-auto flex max-w-3xl flex-col gap-6">
      <PageHeader title="Minha conta" description="Seus dados, sua senha e os aparelhos em que você está conectado." />
      <Suspense fallback={<Skeleton className="h-96" />}>
        <Account />
      </Suspense>
    </div>
  );
}

/** A ordem dos testes importa: o Edge também diz "Chrome", e o Chrome também diz "Safari". */
function describeDevice(userAgent: string | null): { label: string; mobile: boolean } {
  if (!userAgent) return { label: "Aparelho desconhecido", mobile: false };
  const browser = /Edg\//.test(userAgent)
    ? "Edge"
    : /OPR\//.test(userAgent)
      ? "Opera"
      : /Firefox\//.test(userAgent)
        ? "Firefox"
        : /Chrome\//.test(userAgent)
          ? "Chrome"
          : /Safari\//.test(userAgent)
            ? "Safari"
            : "Navegador";
  const system = /Android/.test(userAgent)
    ? "Android"
    : /iPhone|iPad/.test(userAgent)
      ? "iPhone/iPad"
      : /Windows/.test(userAgent)
        ? "Windows"
        : /Mac OS X/.test(userAgent)
          ? "Mac"
          : /Linux/.test(userAgent)
            ? "Linux"
            : null;
  return { label: system ? `${browser} no ${system}` : browser, mobile: /Android|iPhone|iPad|Mobile/.test(userAgent) };
}

async function Account() {
  const [me, sessions, now] = await Promise.all([getMe(), getSessions(), getRequestTime()]);
  const ordered = [...sessions].sort((a, b) => Number(b.current) - Number(a.current));

  return (
    <div className="flex flex-col gap-6">
      <section aria-labelledby="profile-title">
        <Card className="flex flex-col gap-4 p-5">
          <h2 id="profile-title" className="text-base font-semibold">
            Seus dados
          </h2>
          <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-[15px]">
            <dt className="text-muted">Nome</dt>
            <dd className="text-ink-strong">{me.name}</dd>
            <dt className="text-muted">E-mail</dt>
            <dd className="flex flex-wrap items-center gap-2 text-ink-strong">
              {me.email}
              {me.emailVerified ? (
                <span className="inline-flex items-center gap-1 rounded-full bg-success/12 px-2.5 py-0.5 text-sm text-success">
                  <BadgeCheck className="h-4 w-4" aria-hidden="true" /> Confirmado
                </span>
              ) : (
                <span className="inline-flex items-center gap-1 rounded-full bg-warning/12 px-2.5 py-0.5 text-sm text-warning">
                  <MailWarning className="h-4 w-4" aria-hidden="true" /> Não confirmado
                </span>
              )}
            </dd>
          </dl>
          {me.emailVerified ? null : (
            <div className="flex flex-col gap-2 border-t border-line pt-4">
              <p className="text-[15px] text-muted">
                Confirme seu e-mail para garantir que você consegue recuperar a conta se esquecer a senha.
              </p>
              <ActionButton action="resendVerification" label="Mandar link de confirmação" pendingLabel="Enviando..." />
            </div>
          )}
        </Card>
      </section>

      <section aria-labelledby="password-title">
        <Card className="flex flex-col gap-3 p-5">
          <h2 id="password-title" className="text-base font-semibold">
            Senha
          </h2>
          <p className="text-[15px] text-muted">
            Para trocar a senha, mandamos um link para o seu e-mail. Assim, ninguém troca a sua senha só por ter pego o
            computador aberto. Ao trocar, todos os aparelhos saem da conta.
          </p>
          <ActionButton action="sendPasswordLink" label="Mandar link para trocar a senha" pendingLabel="Enviando..." />
        </Card>
      </section>

      <section aria-labelledby="sessions-title" className="flex flex-col gap-2">
        <h2 id="sessions-title" className="text-base font-semibold">
          Aparelhos conectados <span className="font-normal text-muted">({sessions.length})</span>
        </h2>
        <p className="text-[15px] text-muted">Não reconhece algum? Desconecte e troque sua senha.</p>
        <Card className="divide-y divide-line">
          {ordered.map((session) => {
            const device = describeDevice(session.userAgent);
            const Icon = device.mobile ? Smartphone : Laptop;
            return (
              <div key={session.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 p-4">
                <Icon className="h-6 w-6 shrink-0 text-faint" aria-hidden="true" />
                <div className="min-w-0 flex-1">
                  <p className="text-[15px] font-medium text-ink-strong">
                    {device.label}
                    {session.current ? (
                      <span className="ml-2 rounded-full bg-success/12 px-2 py-0.5 text-xs font-normal text-success">
                        Este aparelho
                      </span>
                    ) : null}
                  </p>
                  <p className="text-sm text-muted">
                    Último uso {formatRelative(session.lastUsedAt, now)} · conectado {formatRelative(session.createdAt, now)}
                    {session.ipAddress ? <> · IP {session.ipAddress}</> : null}
                  </p>
                </div>
                {session.current ? (
                  // Desconectar este aparelho é sair: usa o logout normal, que também apaga os cookies.
                  <form action={logout}>
                    <button type="submit" className="h-9 rounded-lg px-3 text-sm text-muted hover:bg-surface-2 hover:text-ink">
                      Sair
                    </button>
                  </form>
                ) : (
                  <RevokeSessionButton sessionId={session.id} device={device.label} />
                )}
              </div>
            );
          })}
        </Card>
      </section>

      <section aria-labelledby="data-title">
        <Card className="flex flex-col gap-3 p-5">
          <h2 id="data-title" className="text-base font-semibold">
            Seus dados
          </h2>
          <p className="text-[15px] text-muted">
            Baixe uma cópia dos seus dados pessoais: perfil, organizações, aparelhos conectados e o que você fez em cada
            organização. Saiba mais na{" "}
            <Link href="/privacidade" className="text-link hover:underline">
              Política de Privacidade
            </Link>
            .
          </p>
          <div>
            <a
              href="/account/export"
              download
              className="inline-flex items-center rounded-md border border-line px-3 py-2 text-sm font-medium text-ink hover:border-line-strong"
            >
              Baixar meus dados (JSON)
            </a>
          </div>
        </Card>
      </section>

      <section aria-labelledby="delete-title">
        <Card className="flex flex-col gap-3 border-danger/30 p-5">
          <h2 id="delete-title" className="text-base font-semibold text-danger">
            Excluir conta
          </h2>
          <ul className="list-disc pl-5 text-[15px] text-muted">
            <li>Sua conta, seus acessos e seus aparelhos conectados são apagados na hora. Não dá para desfazer.</li>
            <li>Organizações em que você é a única pessoa são apagadas junto, com tudo dentro.</li>
            <li>
              Nas organizações com outras pessoas, o histórico continua, mas sem o seu nome e sem o seu IP. Se você for o
              único dono, passe a posse para alguém antes.
            </li>
          </ul>
          <DeleteAccount />
        </Card>
      </section>
    </div>
  );
}
