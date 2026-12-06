"use server";

import { unstable_rethrow } from "next/navigation";
import { api, errorMessage } from "@/lib/api";
import type { EventDetail } from "@/lib/types";

export type EventDetailResult = { detail?: EventDetail; error?: string };

/**
 * Leitura chamada pelo navegador sob demanda (botão "Payload").
 * A API confere o papel (DEVELOPER+) e o isolamento entre organizações.
 */
export async function loadEventDetail(organizationId: string, projectId: string, eventId: string): Promise<EventDetailResult> {
  try {
    const detail = await api<EventDetail>(`/api/organizations/${organizationId}/projects/${projectId}/events/${eventId}`);
    return { detail };
  } catch (error) {
    unstable_rethrow(error);
    return { error: errorMessage(error) };
  }
}
