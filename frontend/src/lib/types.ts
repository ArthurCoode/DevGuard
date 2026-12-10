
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
  emailVerified: boolean;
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

export type SourceType = "POSTGRESQL" | "CSV";
export type SourceStatus = "UNTESTED" | "CONNECTED" | "FAILED" | "READY";

export type DataSource = {
  id: string;
  name: string;
  type: SourceType;
  status: SourceStatus;
  environment: { id: string; name: string };
  owner: { id: string; name: string } | null;
  /** A senha nunca vem: só se existe e quando foi trocada. */
  postgres: {
    host: string;
    port: number;
    database: string;
    username: string;
    sslMode: string;
    passwordSet: boolean;
    passwordUpdatedAt: string | null;
  } | null;
  csv: { fileName: string; columns: string[]; rowCount: number } | null;
  lastTestedAt: string | null;
  lastTestError: string | null;
  lastUsedAt: string | null;
  createdAt: string;
  updatedAt: string;
};

export type ConnectionTest = {
  ok: boolean;
  status: SourceStatus;
  serverVersion: string | null;
  latencyMs: number;
  tables: string[];
  error: string | null;
};

export type CsvPreview = { columns: string[]; rows: Record<string, string>[]; totalRows: number };

export type Transform = "NONE" | "LOWERCASE" | "UPPERCASE" | "DIGITS_ONLY";
export type ComparisonType = "TEXT" | "NUMBER" | "DATE" | "STATUS";

export type Comparison = {
  left: string;
  right: string;
  type: ComparisonType;
  transform: Transform;
  tolerance: number | null;
  toleranceMinutes: number | null;
  statusMap: Record<string, string> | null;
};

export type RuleSpec = {
  key: { left: string; right: string; transform: Transform };
  checks: { missingInRight: boolean; missingInLeft: boolean; duplicates: boolean };
  comparisons: Comparison[];
  timeZone: string;
};

export type IntegrityRule = {
  id: string;
  name: string;
  description: string | null;
  left: { source: { id: string; name: string; type: SourceType }; table: string | null };
  right: { source: { id: string; name: string; type: SourceType }; table: string | null };
  spec: RuleSpec;
  frequencyMinutes: number;
  enabled: boolean;
  nextRunAt: string | null;
  lastRunAt: string | null;
  createdAt: string;
  updatedAt: string;
};

export type RunStatus = "RUNNING" | "SUCCEEDED" | "FAILED";

export type IntegrityRun = {
  id: string;
  ruleId: string;
  trigger: "SCHEDULED" | "MANUAL";
  status: RunStatus;
  leftSource: string;
  rightSource: string;
  startedAt: string;
  finishedAt: string | null;
  durationMs: number | null;
  leftRows: number | null;
  rightRows: number | null;
  analyzed: number | null;
  valid: number | null;
  skipped: number | null;
  divergences: number | null;
  newDivergences: number | null;
  reappeared: number | null;
  cleared: number | null;
  truncated: boolean;
  error: string | null;
};

export type DivergenceType =
  | "MISSING_IN_RIGHT"
  | "MISSING_IN_LEFT"
  | "DUPLICATE"
  | "VALUE_MISMATCH"
  | "STATUS_MISMATCH"
  | "TIME_MISMATCH";
export type DivergenceStatus = "NEW" | "INVESTIGATING" | "ACKNOWLEDGED" | "RESOLVED" | "IGNORED";
export type Severity = "LOW" | "MEDIUM" | "HIGH" | "CRITICAL";

export type UserRef = { id: string; name: string };

export type Divergence = {
  id: string;
  ruleId: string;
  ruleName: string;
  type: DivergenceType;
  severity: Severity;
  recordKey: string;
  field: string | null;
  /** null para VIEWER (valuesHidden = true): podem ser dados do cliente. */
  leftValue: string | null;
  rightValue: string | null;
  valuesHidden: boolean;
  message: string;
  status: DivergenceStatus;
  assignee: UserRef | null;
  stillPresent: boolean;
  firstSeenAt: string;
  lastSeenAt: string;
  clearedAt: string | null;
  occurrenceCount: number;
};

export type DivergenceEvent = {
  id: string;
  action: string;
  /** null = a própria DevGuard (motor de verificação). */
  actor: UserRef | null;
  fromStatus: DivergenceStatus | null;
  toStatus: DivergenceStatus | null;
  note: string | null;
  createdAt: string;
};

export type DivergenceDetail = {
  divergence: Divergence;
  resolutionNote: string | null;
  resolvedBy: UserRef | null;
  resolvedAt: string | null;
  lastRunId: string | null;
  events: DivergenceEvent[];
};

export type DivergenceSummary = {
  byStatus: Record<DivergenceStatus, number>;
  open: number;
  openBySeverity: Record<Severity, number>;
  openUnassigned: number;
  openStillPresent: number;
};

export type Member = { userId: string; name: string; email: string; role: Role; joinedAt: string };

export type IncidentStatus = "OPEN" | "INVESTIGATING" | "MITIGATED" | "RESOLVED";
export type SignalKind = "ALERT" | "DIVERGENCES" | "INTEGRITY_RUN_FAILED";
export type Confidence = "LOW" | "MEDIUM" | "HIGH";

export type Incident = {
  id: string;
  number: number;
  key: string;
  title: string;
  status: IncidentStatus;
  severity: Severity;
  assignee: UserRef | null;
  openedAt: string;
  lastSignalAt: string;
  signalCount: number;
  /** Calculado na API a partir da origem. */
  activeSignals: number;
  resolvedAt: string | null;
};

export type IncidentSignal = {
  id: string;
  kind: SignalKind;
  severity: Severity;
  title: string;
  occurredAt: string;
  active: boolean;
  alertId: string | null;
  alertType: string | null;
  integrityRuleId: string | null;
  integrityRuleName: string | null;
  divergenceCount: number | null;
  divergenceTypes: DivergenceType[];
};

export type Hypothesis = {
  code: string;
  title: string;
  confidence: Confidence;
  explanation: string;
  evidence: { signalId: string; title: string; active: boolean }[];
  checks: string[];
};

export type IncidentEvent = {
  id: string;
  action: string;
  actor: UserRef | null;
  fromStatus: IncidentStatus | null;
  toStatus: IncidentStatus | null;
  note: string | null;
  createdAt: string;
};

export type IncidentDetail = {
  incident: Incident;
  severityLocked: boolean;
  acknowledgedAt: string | null;
  mitigatedAt: string | null;
  resolvedBy: UserRef | null;
  rootCause: string | null;
  resolutionSummary: string | null;
  diagnosis: { hypotheses: Hypothesis[]; observations: string[] };
  signals: IncidentSignal[];
  events: IncidentEvent[];
  recentChanges: RecentChange[];
};

export type IncidentSummary = {
  byStatus: Record<IncidentStatus, number>;
  active: number;
  activeBySeverity: Record<Severity, number>;
  activeUnassigned: number;
  /** Médias em minutos nos últimos 30 dias; null = nenhum incidente no período. */
  meanMinutesToAcknowledge: number | null;
  meanMinutesToResolve: number | null;
  resolvedLast30Days: number;
};

export type AuditLog = {
  id: string;
  at: string;
  action: string;
  category: string;
  /** null: ação do sistema ou conta já excluída. */
  actor: { id: string; name: string; email: string } | null;
  targetType: string | null;
  targetId: string | null;
  targetLabel: string | null;
  project: { id: string; name: string } | null;
  details: Record<string, unknown>;
  ipAddress: string | null;
};

export type Invitation = { id: string; email: string; role: Role; createdAt: string; expiresAt: string };

/** O token só existe nesta resposta: o banco guarda apenas o hash. */
export type CreatedInvitation = { invitation: Invitation; token: string };

export type JoinedOrganization = { id: string; name: string; slug: string; role: Role };

/** current: é o aparelho fazendo esta consulta. */
export type UserSession = {
  id: string;
  userAgent: string | null;
  ipAddress: string | null;
  createdAt: string;
  lastUsedAt: string;
  expiresAt: string;
  current: boolean;
};

// ------------------------------------------------------------------ Mudanças (Pull Requests)

export type RiskLevel = "LOW" | "MEDIUM" | "HIGH" | "CRITICAL";
export type PullRequestState = "OPEN" | "CLOSED" | "MERGED";

export type PullRequest = {
  id: string;
  repository: string;
  number: number;
  title: string;
  author: string | null;
  url: string | null;
  state: PullRequestState;
  draft: boolean;
  baseBranch: string | null;
  headBranch: string | null;
  additions: number;
  deletions: number;
  changedFiles: number;
  riskScore: number;
  riskLevel: RiskLevel;
  openedAt: string;
  mergedAt: string | null;
  closedAt: string | null;
};

export type RiskFactor = { code: string; title: string; detail: string; points: number };
export type ChangedFile = { path: string; status: string; additions: number; deletions: number };

export type PullRequestDetail = {
  pullRequest: PullRequest;
  headSha: string | null;
  factors: RiskFactor[];
  /** null = lista de arquivos não buscada (integração sem token). */
  files: ChangedFile[] | null;
  analyzedAt: string;
};

export type GitHubIntegration = {
  configured: boolean;
  repository: string | null;
  webhookUrl: string;
  hasAccessToken: boolean;
  lastDeliveryAt: string | null;
  lastDeliveryStatus: string | null;
  createdAt: string | null;
};

export type SavedGitHubIntegration = { integration: GitHubIntegration; webhookSecret: string | null };

export type RecentChange = {
  id: string;
  number: number;
  title: string;
  url: string | null;
  author: string | null;
  riskLevel: RiskLevel;
  riskScore: number;
  mergedAt: string;
  minutesBeforeFirstSignal: number;
};

// ------------------------------------------------------------------ Planos

export type PlanUsage = {
  plan: "FREE" | "PRO" | "BUSINESS";
  label: string;
  projects: number;
  /** -1 = sem limite */
  maxProjects: number;
  members: number;
  pendingInvitations: number;
  maxMembers: number;
};
