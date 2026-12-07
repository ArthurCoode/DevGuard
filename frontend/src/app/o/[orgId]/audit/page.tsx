import type { Metadata } from "next";
import Form from "next/form";
import Link from "next/link";
import { Suspense } from "react";
import { History } from "lucide-react";
import { HelpBox } from "@/components/help";
import { Button, Card, EmptyState, PageHeader, Skeleton, cn } from "@/components/ui";
import { AUDIT_GROUPS, describe, type AuditGroupKey } from "@/lib/audit";
import { getAuditLogs, getMembers, getMembership, getRequestTime } from "@/lib/data";
import { formatRelative } from "@/lib/format";
import { TERMS } from "@/lib/glossary";
import { isAtLeast, type AuditLog } from "@/lib/types";

export const metadata: Metadata = { title: TERMS.audit.label };

/**
 * HISTÓRICO DE ATIVIDADES (auditoria). A pergunta da tela é "quem mexeu
 * nisso?" — então cada linha é uma FRASE ("Arthur revogou a chave de
 * integração “backend” no projeto Loja"), agrupada por dia, com o detalhe
 * técnico (código da ação, IP) escondido em "Detalhes" para quem precisar.
 */
export default function AuditPage({ params, searchParams }: PageProps<"/o/[orgId]/audit">) {
  return (
    <div className="mx-auto flex max-w-4xl flex-col gap-6">
      <PageHeader title={TERMS.audit.label} description="Quem fez o quê, e quando, em todos os projetos da empresa." />
      <HelpBox termKey="audit" />
      <Suspense fallback={<Skeleton className="h-96" />}>
        <AuditList params={params} searchParams={searchParams} />
      </Suspense>
    </div>
  );
}

type SearchParams = Record<string, string | string[] | undefined>;

function single(value: string | string[] | undefined): string | undefined {
  const result = Array.isArray(value) ? value[0] : value;
  return result?.trim() || undefined;
}

const dayFormat = new Intl.DateTimeFormat("pt-BR", { dateStyle: "full", timeZone: "America/Sao_Paulo" });
const timeFormat = new Intl.DateTimeFormat("pt-BR", { hour: "2-digit", minute: "2-digit", timeZone: "America/Sao_Paulo" });
const dayKey = new Intl.DateTimeFormat("en-CA", { timeZone: "America/Sao_Paulo" }); // "2026-12-07"

/** "Hoje", "Ontem" ou "segunda-feira, 7 de dezembro de 2026" — sempre no fuso de São Paulo. */
function dayLabel(iso: string, now: number): string {
  const key = dayKey.format(new Date(iso));
  if (key === dayKey.format(new Date(now))) return "Hoje";
  if (key === dayKey.format(new Date(now - 86_400_000))) return "Ontem";
  const label = dayFormat.format(new Date(iso));
  return label.charAt(0).toUpperCase() + label.slice(1);
}

async function AuditList({ params, searchParams }: { params: Promise<{ orgId: string }>; searchParams: Promise<SearchParams> }) {
  const [{ orgId }, query] = await Promise.all([params, searchParams]);
  const membership = await getMembership(orgId);

  // A API já recusa (403); aqui só trocamos o erro por uma explicação.
  if (!isAtLeast(membership.role, "ADMIN")) {
    return (
      <Card className="p-6 text-[15px] text-muted">
        Só administradores e o dono da empresa veem o histórico, porque ele mostra e-mails e de onde cada ação veio.
      </Card>
    );
  }

  const groupKey = (single(query.group) ?? "") as AuditGroupKey;
  const group = AUDIT_GROUPS.find((item) => item.key === groupKey) ?? AUDIT_GROUPS[0];
  const actor = single(query.actor);
  const cursor = single(query.cursor);

  const [page, members, now] = await Promise.all([
    getAuditLogs(orgId, { category: group.categories.join(",") || undefined, actor, cursor }),
    getMembers(orgId),
    getRequestTime(),
  ]);

  const base = `/o/${orgId}/audit`;
  const hrefWith = (extra: Record<string, string | undefined>) => {
    const next = new URLSearchParams();
    for (const [key, value] of Object.entries({ group: group.key || undefined, actor, ...extra })) {
      if (value) next.set(key, value);
    }
    const qs = next.toString();
    return qs ? `${base}?${qs}` : base;
  };

  // Agrupa por dia mantendo a ordem (a API já manda do mais recente para o mais antigo).
  const days: Array<{ label: string; items: AuditLog[] }> = [];
  for (const item of page.items) {
    const label = dayLabel(item.at, now);
    if (days.at(-1)?.label !== label) days.push({ label, items: [] });
    days.at(-1)!.items.push(item);
  }

  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <nav className="flex flex-wrap gap-1" aria-label="Assunto">
          {AUDIT_GROUPS.map((item) => (
            <Link
              key={item.key}
              href={hrefWith({ group: item.key || undefined, cursor: undefined })}
              aria-current={item.key === group.key ? "page" : undefined}
              className={cn(
                "rounded-lg px-3 py-1.5 text-sm",
                item.key === group.key ? "bg-surface-2 font-medium text-ink-strong" : "text-muted hover:text-ink",
              )}
            >
              {item.label}
            </Link>
          ))}
        </nav>
        {/* <Form> do Next: um GET que navega sem recarregar a página inteira. */}
        <Form action={base} className="flex items-center gap-2">
          {group.key ? <input type="hidden" name="group" value={group.key} /> : null}
          <label htmlFor="actor" className="text-sm text-muted">
            Pessoa
          </label>
          <select
            id="actor"
            name="actor"
            defaultValue={actor ?? ""}
            className="h-10 rounded-lg border border-line-strong bg-field px-2.5 text-sm text-ink outline-none focus:border-accent"
          >
            <option value="">Todas</option>
            {members.map((member) => (
              <option key={member.userId} value={member.userId}>
                {member.name}
              </option>
            ))}
          </select>
          <Button type="submit" variant="secondary">
            Filtrar
          </Button>
        </Form>
      </div>

      {page.items.length === 0 ? (
        <EmptyState icon={<History />} title={cursor ? "Não há mais nada para mostrar" : "Nada registrado com esses filtros"}>
          {group.key || actor
            ? "Tente outro assunto ou escolha “Todas” as pessoas."
            : "Assim que alguém criar, mudar ou apagar algo, a ação aparece aqui."}
        </EmptyState>
      ) : (
        days.map((day) => (
          <section key={day.label} aria-label={day.label}>
            <h2 className="mb-2 text-sm font-semibold text-muted">{day.label}</h2>
            <Card className="divide-y divide-line">
              {day.items.map((item) => (
                <AuditRow key={item.id} item={item} orgId={orgId} now={now} />
              ))}
            </Card>
          </section>
        ))
      )}

      <div className="flex justify-end gap-3">
        {cursor ? (
          <Link href={hrefWith({ cursor: undefined })} className="text-sm text-muted hover:text-ink">
            Voltar ao início
          </Link>
        ) : null}
        {page.nextCursor ? (
          <Link href={hrefWith({ cursor: page.nextCursor })} className="text-sm font-medium text-link hover:underline">
            Ver mais antigos →
          </Link>
        ) : null}
      </div>
    </div>
  );
}

function initials(name: string): string {
  const parts = name.trim().split(/\s+/);
  return ((parts[0]?.[0] ?? "") + (parts.length > 1 ? parts[parts.length - 1][0] : "")).toUpperCase();
}

function AuditRow({ item, orgId, now }: { item: AuditLog; orgId: string; now: number }) {
  const sentence = describe(item);
  const who = item.actor?.name ?? "Sistema";

  return (
    <article className="flex gap-3 p-4">
      <div
        aria-hidden="true"
        className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-surface-2 text-xs font-bold text-muted"
      >
        {item.actor ? initials(item.actor.name) : "—"}
      </div>
      <div className="min-w-0 flex-1">
        <p className="text-[15px] leading-relaxed text-ink">
          <strong className="font-semibold text-ink-strong">{who}</strong> {sentence.verb}
          {sentence.target ? (
            <>
              {" "}
              <span className="font-medium text-ink-strong">“{sentence.target}”</span>
            </>
          ) : null}
          {sentence.extra ? <> {sentence.extra}</> : null}
          {item.project ? (
            <>
              {" "}
              no projeto{" "}
              <Link href={`/o/${orgId}/projects/${item.project.id}`} className="font-medium text-link hover:underline">
                {item.project.name}
              </Link>
            </>
          ) : null}
        </p>
        <div className="mt-1 flex flex-wrap items-center gap-x-3 text-sm text-faint">
          <time dateTime={item.at} title={new Date(item.at).toISOString()}>
            {timeFormat.format(new Date(item.at))} · {formatRelative(item.at, now)}
          </time>
          {/* <details>: nativo, acessível e sem JavaScript — o detalhe técnico fica a um clique. */}
          <details className="group">
            <summary className="cursor-pointer list-none text-sm text-muted hover:text-ink">Detalhes</summary>
            <dl className="mt-2 grid grid-cols-[auto_1fr] gap-x-3 gap-y-1 rounded-lg bg-canvas p-3 text-xs">
              <dt className="text-faint">Ação</dt>
              <dd className="font-mono text-muted">{item.action}</dd>
              {item.actor ? (
                <>
                  <dt className="text-faint">E-mail</dt>
                  <dd className="text-muted">{item.actor.email}</dd>
                </>
              ) : null}
              <dt className="text-faint">Endereço (IP)</dt>
              <dd className="font-mono text-muted">{item.ipAddress ?? "—"}</dd>
              {Object.keys(item.details).length > 0 ? (
                <>
                  <dt className="text-faint">Dados</dt>
                  <dd>
                    <pre className="whitespace-pre-wrap break-all font-mono text-muted">
                      {JSON.stringify(item.details, null, 2)}
                    </pre>
                  </dd>
                </>
              ) : null}
            </dl>
          </details>
        </div>
      </div>
    </article>
  );
}
