package com.devguard.incident;

import com.devguard.incident.DiagnosisEngine.Diagnosis;
import com.devguard.incident.IncidentCorrelator.Status;
import com.devguard.incident.IncidentDtos.EventView;
import com.devguard.incident.IncidentDtos.IncidentDetail;
import com.devguard.incident.IncidentDtos.IncidentView;
import com.devguard.incident.IncidentDtos.Page;
import com.devguard.incident.IncidentDtos.SignalView;
import com.devguard.incident.IncidentDtos.UserRef;
import com.devguard.incident.IncidentRepository.Filter;
import com.devguard.incident.IncidentRepository.IncidentRow;
import com.devguard.incident.IncidentRepository.SignalRow;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Incidentes pela API. Nesta etapa (3.1), leitura: lista e detalhe.
 * Ler é para todos da organização (VIEWER+): incidente é exatamente o tipo
 * de coisa que gestão, suporte e financeiro precisam acompanhar.
 */
@Service
public class IncidentService {

    static final int DEFAULT_LIMIT = 25;
    static final int MAX_LIMIT = 100;

    private final IncidentRepository repository;
    private final ProjectRepository projectRepository;
    private final OrganizationAccess access;

    public IncidentService(IncidentRepository repository, ProjectRepository projectRepository,
                           OrganizationAccess access) {
        this.repository = repository;
        this.projectRepository = projectRepository;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public Page<IncidentView> list(UUID organizationId, UUID userId, UUID projectId, Set<Status> statuses,
                                   String cursor, Integer limit) {
        access.require(organizationId, userId, Role.VIEWER);
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));

        int pageSize = limit == null ? DEFAULT_LIMIT : Math.clamp(limit, 1, MAX_LIMIT);
        IncidentCursor decoded = null;
        if (cursor != null && !cursor.isBlank()) {
            decoded = IncidentCursor.decode(cursor).orElseThrow(() -> new BadRequestException("cursor inválido."));
        }
        List<IncidentRow> rows = repository.list(organizationId, projectId, new Filter(
                statuses == null ? null : List.copyOf(statuses),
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
    public IncidentDetail get(UUID organizationId, UUID userId, UUID projectId, UUID incidentId) {
        access.require(organizationId, userId, Role.VIEWER);
        IncidentRow row = repository.find(organizationId, projectId, incidentId)
                .orElseThrow(() -> new NotFoundException("Incidente não encontrado."));
        return detail(row);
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
        return new IncidentDetail(view(row), row.severityLocked(), row.acknowledgedAt(), row.mitigatedAt(),
                ref(row.resolvedById(), row.resolvedByName()), row.rootCause(), row.resolutionSummary(),
                diagnose(signalRows), signals, events);
    }

    /** Calculado a cada leitura: regra nova ou melhorada vale até para incidentes antigos. */
    static Diagnosis diagnose(List<SignalRow> rows) {
        return DiagnosisEngine.diagnose(rows.stream()
                .map(s -> new DiagnosisEngine.Signal(s.id(), s.kind(), s.alertType(),
                        new HashSet<>(s.divergenceTypes()), s.title(), s.active(), s.occurredAt()))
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
