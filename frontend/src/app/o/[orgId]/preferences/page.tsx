import type { Metadata } from "next";
import { Suspense } from "react";
import { Card, PageHeader, Skeleton } from "@/components/ui";
import { getMembership, getNotificationPreferences } from "@/lib/data";
import { EmailAlertsToggle } from "./email-alerts-toggle";

export const metadata: Metadata = { title: "Preferências" };

/**
 * Preferências DO USUÁRIO nesta organização. A mesma pessoa pode querer
 * e-mails da empresa onde trabalha e não do cliente que só acompanha.
 */
export default function PreferencesPage({ params }: PageProps<"/o/[orgId]/preferences">) {
  return (
    <div className="mx-auto max-w-3xl">
      <PageHeader title="Preferências" description="Como a DevGuard avisa você nesta organização." />
      <Suspense fallback={<Skeleton className="h-24" />}>
        <Preferences params={params} />
      </Suspense>
    </div>
  );
}

async function Preferences({ params }: { params: Promise<{ orgId: string }> }) {
  const { orgId } = await params;
  const [membership, preferences] = await Promise.all([getMembership(orgId), getNotificationPreferences(orgId)]);

  return (
    <Card className="flex flex-wrap items-center justify-between gap-4 p-4">
      <div className="max-w-md">
        <p className="text-sm font-medium">Alertas por e-mail</p>
        <p className="mt-1 text-xs text-muted">
          Receba um e-mail quando um alerta de qualquer projeto de <strong className="text-ink">{membership.name}</strong>{" "}
          abrir e quando ele for resolvido.
        </p>
      </div>
      <EmailAlertsToggle organizationId={orgId} initial={preferences.emailAlerts} />
    </Card>
  );
}
