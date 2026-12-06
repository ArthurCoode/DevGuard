/**
 * Tipos das respostas da API (espelham os DTOs do backend).
 * Datas chegam como string ISO-8601 no JSON.
 */

export type Role = "OWNER" | "ADMIN" | "DEVELOPER" | "VIEWER";

export type OrganizationMembership = {
  id: string;
  name: string;
  slug: string;
  role: Role;
};

export type Me = {
  id: string;
  name: string;
  email: string;
  organizations: OrganizationMembership[];
};

export type Environment = {
  id: string;
  name: string;
  slug: string;
  createdAt: string;
};

export type Project = {
  id: string;
  name: string;
  slug: string;
  description: string | null;
  environments: Environment[];
  createdAt: string;
  updatedAt: string;
};

export type ApiKey = {
  id: string;
  name: string;
  prefix: string;
  createdAt: string;
  lastUsedAt: string | null;
  revokedAt: string | null;
};

export type CreatedApiKey = {
  apiKey: ApiKey;
  key: string;
};

/** Hierarquia igual à do backend (Role.isAtLeast). */
const ROLE_LEVEL: Record<Role, number> = { VIEWER: 1, DEVELOPER: 2, ADMIN: 3, OWNER: 4 };

export function isAtLeast(role: Role, minimum: Role): boolean {
  return ROLE_LEVEL[role] >= ROLE_LEVEL[minimum];
}

// ------------------------------------------------------------------ Fase 1: operações

/** Página de resultados com paginação por cursor (keyset). nextCursor nulo = acabou. */
export type Page<T> = {
  items: T[];
  nextCursor: string | null;
};

export type OperationStatus = "OK" | "FAILED";
export type SequenceStatus = "IN_PROGRESS" | "COMPLETED" | "COMPLETED_LATE" | "STALLED";

export type OperationSummary = {
  id: string;
  correlationId: string;
  environment: string;
  status: OperationStatus;
  firstEventAt: string;
  lastEventAt: string;
  durationMs: number;
  eventCount: number;
  failureCount: number;
  lastEventName: string;
  lastEventSource: string;
  sequenceId: string | null;
  sequenceName: string | null;
  sequenceStatus: SequenceStatus | null;
  missingStep: string | null;
};

export type TimelineStep = {
  index: number;
  id: string;
  eventId: string;
  name: string;
  source: string;
  status: "SUCCESS" | "FAILURE";
  errorMessage: string | null;
  occurredAt: string;
  receivedAt: string;
  sinceStartMs: number;
  sincePreviousMs: number | null;
  deliveryDelayMs: number;
  duplicateCount: number;
};

export type StepRef = {
  name: string;
  source: string;
  at: string;
  errorMessage: string | null;
};

export type TimelineSummary = {
  status: OperationStatus;
  eventCount: number;
  failureCount: number;
  firstEventAt: string;
  lastEventAt: string;
  durationMs: number;
  silentForMs: number;
  sources: string[];
  lastStep: StepRef;
  firstFailure: StepRef | null;
  slowestStep: { from: string; to: string; durationMs: number } | null;
};

export type SequenceStepState = "DONE" | "DONE_LATE" | "PENDING" | "MISSING";

export type SequenceProgress = {
  sequenceId: string;
  name: string;
  evaluation: {
    status: SequenceStatus;
    steps: Array<{
      position: number;
      eventName: string;
      state: SequenceStepState;
      deadline: string | null;
      occurredAt: string | null;
    }>;
    missingStep: string | null;
    nextDeadline: string | null;
    lateSteps: string[];
  };
};

export type OperationDetail = {
  id: string;
  correlationId: string;
  environment: string;
  timeline: { summary: TimelineSummary; steps: TimelineStep[] };
  sequence: SequenceProgress | null;
  truncated: boolean;
};

export type EventDetail = {
  event: { id: string; eventId: string; name: string };
  errorMessage: string | null;
  payload: unknown;
  metadata: unknown;
  lastDuplicateAt: string | null;
};

// ------------------------------------------------------------------ Fase 1: sequências e alertas

export type SequenceStep = {
  position: number;
  event: string;
  /** Prazo contado a partir do gatilho (1ª etapa), não da etapa anterior. */
  withinSeconds: number;
};

export type Sequence = {
  id: string;
  name: string;
  enabled: boolean;
  triggerEvent: string;
  steps: SequenceStep[];
  createdAt: string;
  updatedAt: string;
};

export type AlertRuleType = "OPERATIONS_STALLED" | "FAILURE_SPIKE" | "REJECTED_EVENTS" | "NO_EVENTS";

export type AlertRule = {
  id: string;
  name: string;
  type: AlertRuleType;
  threshold: number;
  windowMinutes: number;
  enabled: boolean;
  createdAt: string;
  updatedAt: string;
};

export type Alert = {
  id: string;
  ruleId: string;
  ruleName: string;
  type: AlertRuleType;
  status: "OPEN" | "RESOLVED";
  title: string;
  details: { value?: number; windowMinutes?: number; sampleCorrelationIds?: string[] } | null;
  openedAt: string;
  lastSeenAt: string;
  resolvedAt: string | null;
  occurrenceCount: number;
};

export type NotificationPreferences = {
  emailAlerts: boolean;
};
