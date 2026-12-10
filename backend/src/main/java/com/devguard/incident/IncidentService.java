package com.devguard.incident;

import com.devguard.change.ChangeDtos.RecentChange;
import com.devguard.change.PullRequestService;
import com.devguard.incident.DiagnosisEngine.Diagnosis;
import com.devguard.incident.IncidentCorrelator.Status;
import com.devguard.incident.IncidentDtos.EventView;
import com.devguard.incident.IncidentDtos.IncidentDetail;
import com.devguard.incident.IncidentDtos.IncidentView;
import com.devguard.incident.IncidentDtos.Page;
import com.devguard.incident.IncidentDtos.SignalView;
import com.devguard.incident.IncidentDtos.UserRef;
import com.devguard.incident.IncidentDtos.Summary;
import com.devguard.incident.IncidentRepository.CountRow;
import com.devguard.incident.IncidentRepository.Filter;
import com.devguard.incident.IncidentRepository.Timings;
import com.devguard.integrity.run.DivergenceSync.Severity;
import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.organization.Membership;
import com.devguard.organization.MembershipRepository;
import com.devguard.incident.IncidentRepository.IncidentRow;
import com.devguard.incident.IncidentRepository.SignalRow;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Ler = VIEWER+; agir (status, responsável, gravidade, comentário) = DEVELOPER+.
 * Toda ação humana vira evento na linha do tempo e registro de auditoria.
 */
@Service
public class IncidentService {

    static final int DEFAULT_LIMIT = 25;
    static final int MAX_LIMIT = 100;

    private final IncidentRepository repository;
    private final ProjectRepository projectRepository;
    private final OrganizationAccess access;
    private final MembershipRepository membershipRepository;
    private final AuditService auditService;
    private final PullRequestService pullRequests;

    public IncidentService(IncidentRepository repository, ProjectRepository projectRepository,
                           OrganizationAccess access, MembershipRepository membershipRepository,
                           AuditService auditService, PullRequestService pullRequests) {
        this.repository = repository;
        this.projectRepository = projectRepository;
        this.access = access;
        this.membershipRepository = membershipRepository;
        this.auditService = auditService;
        this.pullRequests = pullRequests;
    }

    public record ListParams(Set<Status> statuses, Set<Severity> severities, String assignee, String cursor,
                             Integer limit) {
    }

    @Transactional(readOnly = true)
    public Page<IncidentView> list(UUID organizationId, UUID userId, UUID projectId, ListParams params) {
        access.require(organizationId, userId, Role.VIEWER);
        requireProject(organizationId, projectId);

        int pageSize = params.limit() == null ? DEFAULT_LIMIT : Math.clamp(params.limit(), 1, MAX_LIMIT);
        IncidentCursor decoded = null;
        if (params.cursor() != null && !params.cursor().isBlank()) {
            decoded = IncidentCursor.decode(params.cursor())
                    .orElseThrow(() -> new BadRequestException("cursor inválido."));
        }
        UUID assigneeId = null;
        boolean unassigned = false;
        if (params.assignee() != null && !params.assignee().isBlank()) {
            switch (params.assignee().trim()) {
                case "me" -> assigneeId = userId;
                case "none" -> unassigned = true;
                default -> assigneeId = parseUuid(params.assignee().trim());
            }
        }
        List<IncidentRow> rows = repository.list(organizationId, projectId, new Filter(
                params.statuses() == null ? null : List.copyOf(params.statuses()),
                params.severities() == null ? null : List.copyOf(params.severities()),
                assigneeId, unassigned,
                decoded == null ? null : decoded.openedAt(),
                decoded == null ? null : decoded.id()), pageSize + 1);

        String next = null;
        if (rows.size() > pageSize) {
            rows = rows.subList(0, pageSize);
            IncidentRow last = rows.getLast();
            next = new IncidentCursor(last.openedAt(), last.id()).encode();
        }
        return new Page<>(rows.stream().map(IncidentService::view).toList(), next);
    }

    @Transactional(readOnly = true)
    public Summary summary(UUID organizationId, UUID userId, UUID projectId) {
        access.require(organizationId, userId, Role.VIEWER);
        requireProject(organizationId, projectId);

        Map<Status, Long> byStatus = new EnumMap<>(Status.class);
        Map<Severity, Long> activeBySeverity = new EnumMap<>(Severity.class);
        for (Status status : Status.values()) {
            byStatus.put(status, 0L);
        }
        for (Severity severity : Severity.values()) {
            activeBySeverity.put(severity, 0L);
        }
        long active = 0;
        long activeUnassigned = 0;
        for (CountRow row : repository.counts(organizationId, projectId)) {
            byStatus.merge(row.status(), row.total(), Long::sum);
            if (row.status() != Status.RESOLVED) {
                active += row.total();
                activeBySeverity.merge(row.severity(), row.total(), Long::sum);
                activeUnassigned += row.unassigned() ? row.total() : 0;
            }
        }
        Timings timings = repository.timings(organizationId, projectId, 30);
        return new Summary(byStatus, active, activeBySeverity, activeUnassigned,
                round(timings.meanMinutesToAcknowledge()), round(timings.meanMinutesToResolve()),
                timings.resolvedInPeriod());
    }

    @Transactional(readOnly = true)
    public IncidentDetail get(UUID organizationId, UUID userId, UUID projectId, UUID incidentId) {
        access.require(organizationId, userId, Role.VIEWER);
        return detail(find(organizationId, projectId, incidentId));
    }

    @Transactional
    public IncidentDetail changeStatus(UUID organizationId, UUID userId, UUID projectId, UUID incidentId,
                                       Status target, String note, String rootCause, String resolutionSummary,
                                       String ipAddress) {
        access.require(organizationId, userId, Role.DEVELOPER);
        Status current = lock(organizationId, projectId, incidentId);
        IncidentWorkflow.Validated valid = IncidentWorkflow.validate(current, target, note, rootCause,
                resolutionSummary);

        repository.changeStatus(incidentId, target, userId, valid.rootCause(), valid.resolutionSummary());
        String eventNote = target == Status.RESOLVED ? valid.resolutionSummary() : valid.note();
        repository.addEvent(incidentId, userId, "STATUS_CHANGED", current, target, eventNote);
        audit(organizationId, userId, "incident.status_changed", incidentId,
                Map.of("from", current.name(), "to", target.name()), ipAddress);
        return detail(find(organizationId, projectId, incidentId));
    }

    /** Responsável: membro desta organização com papel DEVELOPER+ (quem pode agir). */
    @Transactional
    public IncidentDetail assign(UUID organizationId, UUID userId, UUID projectId, UUID incidentId, UUID assigneeId,
                                 String ipAddress) {
        access.require(organizationId, userId, Role.DEVELOPER);
        lock(organizationId, projectId, incidentId);
        IncidentRow before = find(organizationId, projectId, incidentId);
        if (Objects.equals(before.assigneeId(), assigneeId)) {
            return detail(before);
        }
        String assigneeName = null;
        if (assigneeId != null) {
            Membership membership = membershipRepository.findByOrganizationAndUser(organizationId, assigneeId)
                    .orElseThrow(() -> new BadRequestException("Essa pessoa não é membro da organização."));
            if (!membership.getRole().isAtLeast(Role.DEVELOPER)) {
                throw new BadRequestException("Só é possível atribuir a quem tem papel DEVELOPER ou superior.");
            }
            assigneeName = membership.getUser().getName();
        }
        repository.changeAssignee(incidentId, assigneeId);
        repository.addEvent(incidentId, userId, assigneeId == null ? "UNASSIGNED" : "ASSIGNED", null, null,
                assigneeId == null ? before.assigneeName() : assigneeName);
        Map<String, Object> details = new HashMap<>();
        details.put("assigneeUserId", assigneeId == null ? "none" : assigneeId.toString());
        audit(organizationId, userId, "incident.assigned", incidentId, details, ipAddress);
        return detail(find(organizationId, projectId, incidentId));
    }

    @Transactional
    public IncidentDetail changeSeverity(UUID organizationId, UUID userId, UUID projectId, UUID incidentId,
                                         Severity severity, String ipAddress) {
        access.require(organizationId, userId, Role.DEVELOPER);
        lock(organizationId, projectId, incidentId);
        IncidentRow before = find(organizationId, projectId, incidentId);
        if (before.severity() == severity && before.severityLocked()) {
            return detail(before);
        }
        repository.changeSeverity(incidentId, severity);
        repository.addEvent(incidentId, userId, "SEVERITY_CHANGED", null, null, before.severity() + " → " + severity);
        audit(organizationId, userId, "incident.severity_changed", incidentId,
                Map.of("from", before.severity().name(), "to", severity.name()), ipAddress);
        return detail(find(organizationId, projectId, incidentId));
    }

    @Transactional
    public IncidentDetail comment(UUID organizationId, UUID userId, UUID projectId, UUID incidentId, String note) {
        access.require(organizationId, userId, Role.DEVELOPER);
        find(organizationId, projectId, incidentId);
        repository.addEvent(incidentId, userId, "COMMENTED", null, null, note.strip());
        return detail(find(organizationId, projectId, incidentId));
    }

    private Status lock(UUID organizationId, UUID projectId, UUID incidentId) {
        return repository.lockStatus(organizationId, projectId, incidentId)
                .orElseThrow(() -> new NotFoundException("Incidente não encontrado."));
    }

    private IncidentRow find(UUID organizationId, UUID projectId, UUID incidentId) {
        return repository.find(organizationId, projectId, incidentId)
                .orElseThrow(() -> new NotFoundException("Incidente não encontrado."));
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }

    private void audit(UUID organizationId, UUID userId, String action, UUID incidentId, Map<String, Object> details,
                       String ipAddress) {
        auditService.record(new AuditEntry(organizationId, userId, action, "incident", incidentId, details, ipAddress));
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("assignee deve ser 'me', 'none' ou o id de um usuário.");
        }
    }

    private static Double round(Double minutes) {
        return minutes == null ? null : Math.round(minutes * 10) / 10.0;
    }

    IncidentDetail detail(IncidentRow row) {
        List<SignalRow> signalRows = repository.signals(row.id());
        List<SignalView> signals = signalRows.stream()
                .map(s -> new SignalView(s.id(), s.kind(), s.severity(), s.title(), s.occurredAt(), s.active(),
                        s.alertId(), s.alertType(), s.integrityRuleId(), s.integrityRuleName(), s.divergenceCount(),
                        s.divergenceTypes()))
                .toList();
        List<EventView> events = repository.events(row.id()).stream()
                .map(e -> new EventView(e.id(), e.action(), ref(e.actorId(), e.actorName()), e.fromStatus(),
                        e.toStatus(), e.note(), e.createdAt()))
                .toList();
        List<RecentChange> changes = signalRows.stream().map(SignalRow::occurredAt).min(Instant::compareTo)
                .map(first -> pullRequests.mergedBefore(row.projectId(), first))
                .orElse(List.of());
        return new IncidentDetail(view(row), row.severityLocked(), row.acknowledgedAt(), row.mitigatedAt(),
                ref(row.resolvedById(), row.resolvedByName()), row.rootCause(), row.resolutionSummary(),
                diagnose(signalRows, changes), signals, events, changes);
    }

    /** Calculado a cada leitura: regra nova vale até para incidentes antigos. */
    static Diagnosis diagnose(List<SignalRow> rows, List<RecentChange> changes) {
        return DiagnosisEngine.diagnose(rows.stream()
                        .map(s -> new DiagnosisEngine.Signal(s.id(), s.kind(), s.alertType(),
                                new HashSet<>(s.divergenceTypes()), s.title(), s.active(), s.occurredAt()))
                        .toList(),
                changes.stream()
                        .map(c -> new DiagnosisEngine.Change(c.id(), c.number(), c.title(), c.riskLevel(), c.mergedAt()))
                        .toList());
    }

    static IncidentView view(IncidentRow row) {
        return new IncidentView(row.id(), row.number(), "INC-" + row.number(), row.title(), row.status(),
                row.severity(), ref(row.assigneeId(), row.assigneeName()), row.openedAt(), row.lastSignalAt(),
                row.signalCount(), row.activeSignals(), row.resolvedAt());
    }

    private static UserRef ref(UUID id, String name) {
        return id == null ? null : new UserRef(id, name);
    }
}
