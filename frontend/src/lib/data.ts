import "server-only";

import { cache } from "react";
import { connection } from "next/server";
import { notFound } from "next/navigation";
import { ApiError, api } from "./api";
import type {
  Alert,
  AuditLog,
  Invitation,
  UserSession,
  AlertRule,
  ApiKey,
  DataSource,
  Divergence,
  DivergenceDetail,
  DivergenceSummary,
  GitHubIntegration,
  Incident,
  IncidentDetail,
  IncidentSummary,
  IntegrityRule,
  IntegrityRun,
  Member,
  Me,
  NotificationPreferences,
  OperationDetail,
  OperationSummary,
  OrganizationMembership,
  Page,
  PlanUsage,
  Project,
  PullRequest,
  PullRequestDetail,
  Sequence,
} from "./types";

/**
 * cache() do React: dentro de uma mesma requisição, chamadas repetidas reaproveitam o resultado
 * (não é cache entre usuários nem entre requisições).
 */

export const getMe = cache(() => api<Me>("/api/me"));

/** Não membro: 404 (não revela que a organização existe). */
export const getMembership = cache(async (organizationId: string): Promise<OrganizationMembership> => {
  const me = await getMe();
  const membership = me.organizations.find((organization) => organization.id === organizationId);
  if (!membership) {
    notFound();
  }
  return membership;
});

export const getProjects = cache((organizationId: string) =>
  api<Project[]>(`/api/organizations/${organizationId}/projects`),
);

export const getProject = cache((organizationId: string, projectId: string) =>
  notFoundOn404(api<Project>(`/api/organizations/${organizationId}/projects/${projectId}`)),
);

export const getApiKeys = cache((organizationId: string, projectId: string) =>
  api<ApiKey[]>(`/api/organizations/${organizationId}/projects/${projectId}/api-keys`),
);

async function notFoundOn404<T>(promise: Promise<T>): Promise<T> {
  try {
    return await promise;
  } catch (error) {
    if (error instanceof ApiError && (error.status === 404 || error.status === 400)) {
      notFound();
    }
    throw error;
  }
}

export type OperationFilters = {
  status?: string;
  sequenceStatus?: string;
  environment?: string;
  correlationId?: string;
  cursor?: string;
};

export async function getOperations(organizationId: string, projectId: string, filters: OperationFilters) {
  const query = new URLSearchParams({ limit: "25" });
  for (const [key, value] of Object.entries(filters)) {
    if (value) query.set(key, value);
  }
  return api<Page<OperationSummary>>(
    `/api/organizations/${organizationId}/projects/${projectId}/operations?${query}`,
  );
}

export const getOperation = cache((organizationId: string, projectId: string, operationId: string) =>
  notFoundOn404(
    api<OperationDetail>(`/api/organizations/${organizationId}/projects/${projectId}/operations/${operationId}`),
  ),
);

const projectPath = (organizationId: string, projectId: string) =>
  `/api/organizations/${organizationId}/projects/${projectId}`;

export const getSequences = cache((organizationId: string, projectId: string) =>
  api<Sequence[]>(`${projectPath(organizationId, projectId)}/sequences`),
);

export const getSequence = cache((organizationId: string, projectId: string, sequenceId: string) =>
  notFoundOn404(api<Sequence>(`${projectPath(organizationId, projectId)}/sequences/${sequenceId}`)),
);

export const getAlertRules = cache((organizationId: string, projectId: string) =>
  api<AlertRule[]>(`${projectPath(organizationId, projectId)}/alert-rules`),
);

export const getAlerts = cache((organizationId: string, projectId: string, status?: "open" | "resolved") =>
  api<Alert[]>(`${projectPath(organizationId, projectId)}/alerts${status ? `?status=${status}` : ""}`),
);

export const getNotificationPreferences = cache((organizationId: string) =>
  api<NotificationPreferences>(`/api/organizations/${organizationId}/notification-preferences`),
);

export const getMembers = cache((organizationId: string) =>
  api<Member[]>(`/api/organizations/${organizationId}/members`),
);

export const getSessions = cache(() => api<UserSession[]>("/api/me/sessions"));

export const getInvitations = cache((organizationId: string) =>
  api<Invitation[]>(`/api/organizations/${organizationId}/invitations`),
);

export const getDataSources = cache((organizationId: string, projectId: string) =>
  api<DataSource[]>(`${projectPath(organizationId, projectId)}/data-sources`),
);

export const getIntegrityRules = cache((organizationId: string, projectId: string) =>
  api<IntegrityRule[]>(`${projectPath(organizationId, projectId)}/integrity-rules`),
);

export const getIntegrityRule = cache((organizationId: string, projectId: string, ruleId: string) =>
  notFoundOn404(api<IntegrityRule>(`${projectPath(organizationId, projectId)}/integrity-rules/${ruleId}`)),
);

export const getIntegrityRuns = cache((organizationId: string, projectId: string, ruleId: string, limit = 20) =>
  api<IntegrityRun[]>(`${projectPath(organizationId, projectId)}/integrity-rules/${ruleId}/runs?limit=${limit}`),
);

export type DivergenceFilters = {
  status?: string;
  severity?: string;
  assignee?: string;
  ruleId?: string;
  type?: string;
  recordKey?: string;
  cursor?: string;
};

export async function getDivergences(organizationId: string, projectId: string, filters: DivergenceFilters) {
  const query = new URLSearchParams({ limit: "25" });
  for (const [key, value] of Object.entries(filters)) {
    if (value) query.set(key, value);
  }
  return api<Page<Divergence>>(`${projectPath(organizationId, projectId)}/divergences?${query}`);
}

export const getDivergenceSummary = cache((organizationId: string, projectId: string) =>
  api<DivergenceSummary>(`${projectPath(organizationId, projectId)}/divergences/summary`),
);

export const getDivergence = cache((organizationId: string, projectId: string, divergenceId: string) =>
  notFoundOn404(api<DivergenceDetail>(`${projectPath(organizationId, projectId)}/divergences/${divergenceId}`)),
);

export type IncidentFilters = { status?: string; severity?: string; assignee?: string; cursor?: string };

export async function getIncidents(organizationId: string, projectId: string, filters: IncidentFilters) {
  const query = new URLSearchParams({ limit: "25" });
  for (const [key, value] of Object.entries(filters)) {
    if (value) query.set(key, value);
  }
  return api<Page<Incident>>(`${projectPath(organizationId, projectId)}/incidents?${query}`);
}

export const getIncidentSummary = cache((organizationId: string, projectId: string) =>
  api<IncidentSummary>(`${projectPath(organizationId, projectId)}/incidents/summary`),
);

export const getIncident = cache((organizationId: string, projectId: string, incidentId: string) =>
  notFoundOn404(api<IncidentDetail>(`${projectPath(organizationId, projectId)}/incidents/${incidentId}`)),
);

/**
 * Um "agora" por requisição, compartilhado: Date.now() em cada componente daria instantes diferentes
 * (e o React acusa). connection() avisa o Next que o valor só existe na requisição.
 */

export const getPlan = cache((organizationId: string) => api<PlanUsage>(`/api/organizations/${organizationId}/plan`));

export type PullRequestFilters = { state?: string; risk?: string; cursor?: string };

export async function getPullRequests(organizationId: string, projectId: string, filters: PullRequestFilters) {
  const query = new URLSearchParams({ limit: "25" });
  for (const [key, value] of Object.entries(filters)) {
    if (value) query.set(key, value);
  }
  return api<Page<PullRequest>>(`${projectPath(organizationId, projectId)}/pull-requests?${query}`);
}

export const getPullRequest = cache((organizationId: string, projectId: string, pullRequestId: string) =>
  notFoundOn404(api<PullRequestDetail>(`${projectPath(organizationId, projectId)}/pull-requests/${pullRequestId}`)),
);

export const getGitHubIntegration = cache((organizationId: string, projectId: string) =>
  api<GitHubIntegration>(`${projectPath(organizationId, projectId)}/github`),
);

export type AuditFilters = { category?: string; actor?: string; cursor?: string };

export async function getAuditLogs(organizationId: string, filters: AuditFilters) {
  const query = new URLSearchParams({ limit: "50" });
  for (const [key, value] of Object.entries(filters)) {
    if (value) query.set(key, value);
  }
  return api<Page<AuditLog>>(`/api/organizations/${organizationId}/audit-logs?${query}`);
}

export const getRequestTime = cache(async () => {
  await connection();
  return Date.now();
});
