import type { Metadata } from "next";
import { Suspense } from "react";
import { HelpBox } from "@/components/help";
import { PlanUsage } from "@/components/plan-usage";
import { Card, PageHeader, Skeleton } from "@/components/ui";
import { getInvitations, getMe, getMembers, getMembership, getRequestTime } from "@/lib/data";
import { formatRelative } from "@/lib/format";
import { TERMS } from "@/lib/glossary";
import { isAtLeast, type Role } from "@/lib/types";
import { InviteForm, LeaveButton, MemberActions, RevokeInvitationButton } from "./team-client";

export const metadata: Metadata = { title: TERMS.team.label };

/* Data e não "em 6 d": criado agora, o convite vence em 6 d 23 h, e "6 d" parece errado para quem leu "7 dias". */
const expiry = new Intl.DateTimeFormat("pt-BR", { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit", timeZone: "America/Sao_Paulo" });

/** Mesma hierarquia do backend (MembershipPolicy): ninguém mexe em quem está acima. */
const LEVEL: Record<Role, number> = { VIEWER: 1, DEVELOPER: 2, ADMIN: 3, OWNER: 4 };
const canManage = (actor: Role, target: Role) => isAtLeast(actor, "ADMIN") && LEVEL[actor] >= LEVEL[target];
const grantable = (actor: Role): Role[] =>
  isAtLeast(actor, "ADMIN") ? (["VIEWER", "DEVELOPER", "ADMIN", "OWNER"] as Role[]).filter((role) => LEVEL[role] <= LEVEL[actor]) : [];

export default function TeamPage({ params }: PageProps<"/o/[orgId]/team">) {
  return (
    <div className="mx-auto flex max-w-4xl flex-col gap-6">
      <PageHeader title={TERMS.team.label} description="Quem usa a DevGuard na sua empresa e o que cada pessoa pode fazer." />
      <HelpBox termKey="team" />
      <Suspense fallback={<Skeleton className="h-96" />}>
        <Team params={params} />
      </Suspense>
    </div>
  );
}

async function Team({ params }: { params: Promise<{ orgId: string }> }) {
  const { orgId } = await params;
  const [me, membership, members, now] = await Promise.all([getMe(), getMembership(orgId), getMembers(orgId), getRequestTime()]);
  const myRole = membership.role;
  const isAdmin = isAtLeast(myRole, "ADMIN");
  // Convites só para ADMIN+: a API devolveria 403 para os outros.
  const invitations = isAdmin ? await getInvitations(orgId) : [];
  const roles = grantable(myRole);

  return (
    <div className="flex flex-col gap-6">
      {isAdmin ? <InviteForm organizationId={orgId} roles={roles} /> : null}
      <PlanUsage organizationId={orgId} show="members" />

      <section aria-labelledby="members-title" className="flex flex-col gap-2">
        <h2 id="members-title" className="text-base font-semibold">
          Pessoas na empresa <span className="font-normal text-muted">({members.length})</span>
        </h2>
        <Card className="divide-y divide-line">
          {members.map((member) => {
            const isMe = member.userId === me.id;
            return (
              <div key={member.userId} className="flex flex-wrap items-center gap-x-4 gap-y-2 p-4">
                <div
                  aria-hidden="true"
                  className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-surface-2 text-xs font-bold text-muted"
                >
                  {member.name.slice(0, 1).toUpperCase()}
                </div>
                <div className="min-w-0 flex-1">
                  <p className="truncate text-[15px] font-medium text-ink-strong">
                    {member.name} {isMe ? <span className="text-sm font-normal text-muted">(você)</span> : null}
                  </p>
                  <p className="truncate text-sm text-muted">
                    {member.email} · entrou {formatRelative(member.joinedAt, now)}
                  </p>
                </div>
                {isMe ? (
                  <LeaveButton organizationId={orgId} myUserId={me.id} role={member.role} />
                ) : (
                  <MemberActions
                    organizationId={orgId}
                    userId={member.userId}
                    name={member.name}
                    role={member.role}
                    roles={canManage(myRole, member.role) ? roles : []}
                  />
                )}
              </div>
            );
          })}
        </Card>
      </section>

      {isAdmin ? (
        <section aria-labelledby="invitations-title" className="flex flex-col gap-2">
          <h2 id="invitations-title" className="text-base font-semibold">
            Convites esperando resposta <span className="font-normal text-muted">({invitations.length})</span>
          </h2>
          {invitations.length === 0 ? (
            <Card className="p-4 text-[15px] text-muted">
              Nenhum convite pendente. Convites aceitos viram pessoas na lista acima; os vencidos somem sozinhos.
            </Card>
          ) : (
            <Card className="divide-y divide-line">
              {invitations.map((invitation) => (
                <div key={invitation.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 p-4">
                  <div className="min-w-0 flex-1">
                    <p className="truncate text-[15px] font-medium text-ink-strong">{invitation.email}</p>
                    <p className="text-sm text-muted">
                      Convidado {formatRelative(invitation.createdAt, now)} · vale até {expiry.format(new Date(invitation.expiresAt))}
                    </p>
                  </div>
                  <RevokeInvitationButton organizationId={orgId} invitationId={invitation.id} email={invitation.email} />
                </div>
              ))}
            </Card>
          )}
          <p className="text-sm text-faint">
            Perdeu o link de um convite? Por segurança ele não aparece de novo: cancele e convide outra vez.
          </p>
        </section>
      ) : null}
    </div>
  );
}
