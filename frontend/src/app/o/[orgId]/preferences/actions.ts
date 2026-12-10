"use server";

import { unstable_rethrow } from "next/navigation";
import { api, errorMessage } from "@/lib/api";

/** Sem userId no corpo: a API usa o usuário do token, então ninguém altera a preferência de outra pessoa. */
export async function updateEmailAlerts(organizationId: string, emailAlerts: boolean): Promise<{ error?: string }> {
  try {
    await api(`/api/organizations/${organizationId}/notification-preferences`, {
      method: "PUT",
      body: { emailAlerts },
    });
    return {};
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}
