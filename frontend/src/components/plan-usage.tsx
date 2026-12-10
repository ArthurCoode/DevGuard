import { getPlan } from "@/lib/data";
import { cn } from "./ui";

/** Uso do plano numa linha. Fica amarelo no limite: o próximo "criar" vai dar o erro de plano. */
export async function PlanUsage({ organizationId, show }: { organizationId: string; show: "projects" | "members" }) {
  const plan = await getPlan(organizationId);
  const used = show === "projects" ? plan.projects : plan.members + plan.pendingInvitations;
  const max = show === "projects" ? plan.maxProjects : plan.maxMembers;
  const atLimit = max >= 0 && used >= max;
  const noun = show === "projects" ? "projetos" : "pessoas";

  return (
    <p className={cn("text-sm", atLimit ? "text-warning" : "text-faint")} data-testid="plan-usage">
      Plano {plan.label}: {max < 0 ? `${used} ${noun}, sem limite` : `${used} de ${max} ${noun}`}
      {show === "members" && plan.pendingInvitations > 0 ? ` (inclui ${plan.pendingInvitations} convite(s) pendente(s))` : ""}
      {atLimit ? ". Limite atingido." : "."}
    </p>
  );
}
