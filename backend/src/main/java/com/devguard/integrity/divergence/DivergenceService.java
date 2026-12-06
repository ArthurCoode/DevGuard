package com.devguard.integrity.divergence;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.integrity.divergence.DivergenceDtos.DivergenceDetail;
import com.devguard.integrity.divergence.DivergenceDtos.DivergenceView;
import com.devguard.integrity.divergence.DivergenceDtos.EventView;
import com.devguard.integrity.divergence.DivergenceDtos.Page;
import com.devguard.integrity.divergence.DivergenceDtos.Summary;
import com.devguard.integrity.divergence.DivergenceDtos.UserRef;
import com.devguard.integrity.divergence.DivergenceStore.CountRow;
import com.devguard.integrity.divergence.DivergenceStore.Filter;
import com.devguard.integrity.divergence.DivergenceStore.Row;
import com.devguard.integrity.rule.IntegrityComparator.FindingType;
import com.devguard.integrity.run.DivergenceSync.Severity;
import com.devguard.integrity.run.DivergenceSync.Status;
import com.devguard.organization.Membership;
import com.devguard.organization.MembershipRepository;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Gestão de divergências (spec 7.7 e 7.8).
 *
 *   ler (lista, detalhe, resumo)                -> VIEWER+ (sem os valores)
 *   ver valores das fontes                      -> DEVELOPER+
 *   status, responsável, gravidade, comentário  -> DEVELOPER+
 *
 * Por que DEVELOPER e não ADMIN para tratar? Quem investiga divergência no
 * dia a dia é o time técnico. Exigir ADMIN criaria um gargalo (ou faria todo
 * mundo virar ADMIN, o que é pior). Mudar a REGRA continua sendo ADMIN.
 *
 * Toda ação humana gera um evento no histórico E um registro de auditoria:
 * o histórico conta a vida da divergência para a equipe; a auditoria é o
 * registro de segurança da organização (quem fez o quê, de qual IP).
 */
@Service
public class DivergenceService {

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 200;

    /** Filtros vindos da URL, ainda "crus". */
    public record ListParams(UUID ruleId, Set<Status> statuses, Set<Severity> severities, FindingType type,
                             String assignee, Boolean stillPresent, String recordKey, String cursor, Integer limit) {
    }

    private final DivergenceStore store;
    private final ProjectRepository projectRepository;
    private final MembershipRepository membershipRepository;
    private final OrganizationAccess access;
    private final AuditService auditService;

    public DivergenceService(DivergenceStore store, ProjectRepository projectRepository,
                             MembershipRepository membershipRepository, OrganizationAccess access,
                             AuditService auditService) {
        this.store = store;
        this.projectRepository = projectRepository;
        this.membershipRepository = membershipRepository;
        this.access = access;
        this.auditService = auditService;
    }

    // ----------------------------------------------------------------- leitura

    @Transactional(readOnly = true)
    public Page<DivergenceView> list(UUID organizationId, UUID userId, UUID projectId, ListParams params) {
        boolean showValues = showValues(organizationId, userId);
        requireProject(organizationId, projectId);

        int limit = params.limit() == null ? DEFAULT_LIMIT : Math.clamp(params.limit(), 1, MAX_LIMIT);
        DivergenceCursor cursor = null;
        if (params.cursor() != null && !params.cursor().isBlank()) {
            cursor = DivergenceCursor.decode(params.cursor())
                    .orElseThrow(() -> new BadRequestException("cursor inválido."));
        }
        // assignee: "me" (eu), "none" (sem responsável) ou o id de alguém.
        UUID assigneeId = null;
        boolean unassigned = false;
        if (params.assignee() != null && !params.assignee().isBlank()) {
            switch (params.assignee().trim()) {
                case "me" -> assigneeId = userId;
                case "none" -> unassigned = true;
                default -> assigneeId = parseUuid(params.assignee().trim());
            }
        }
        String recordKey = params.recordKey() == null || params.recordKey().isBlank() ? null : params.recordKey().trim();

        List<Row> rows = store.list(organizationId, projectId, new Filter(params.ruleId(), params.statuses(),
                params.severities(), params.type(), assigneeId, unassigned, params.stillPresent(), recordKey, cursor),
                limit + 1);
        // Pedimos UM a mais: se veio, existe próxima página.
        String next = null;
        if (rows.size() > limit) {
            rows = rows.subList(0, limit);
            Row last = rows.getLast();
            next = new DivergenceCursor(last.lastSeenAt(), last.id()).encode();
        }
        return new Page<>(rows.stream().map(row -> view(row, showValues)).toList(), next);
    }

    @Transactional(readOnly = true)
    public DivergenceDetail get(UUID organizationId, UUID userId, UUID projectId, UUID divergenceId) {
        boolean showValues = showValues(organizationId, userId);
        return detail(find(organizationId, projectId, divergenceId), showValues);
    }

    @Transactional(readOnly = true)
    public Summary summary(UUID organizationId, UUID userId, UUID projectId, UUID ruleId) {
        access.require(organizationId, userId, Role.VIEWER);
        requireProject(organizationId, projectId);

        Map<Status, Long> byStatus = new EnumMap<>(Status.class);
        Map<Severity, Long> openBySeverity = new EnumMap<>(Severity.class);
        for (Status status : Status.values()) {
            byStatus.put(status, 0L);
        }
        for (Severity severity : Severity.values()) {
            openBySeverity.put(severity, 0L);
        }
        long open = 0;
        long openUnassigned = 0;
        long openStillPresent = 0;
        for (CountRow row : store.counts(organizationId, projectId, ruleId)) {
            byStatus.merge(row.status(), row.total(), Long::sum);
            if (DivergenceWorkflow.OPEN.contains(row.status())) {
                open += row.total();
                openBySeverity.merge(row.severity(), row.total(), Long::sum);
                openUnassigned += row.unassigned() ? row.total() : 0;
                openStillPresent += row.stillPresent() ? row.total() : 0;
            }
        }
        return new Summary(byStatus, open, openBySeverity, openUnassigned, openStillPresent);
    }

    // ------------------------------------------------------------------- ações

    @Transactional
    public DivergenceDetail changeStatus(UUID organizationId, UUID userId, UUID projectId, UUID divergenceId,
                                         Status target, String note, String ipAddress) {
        access.require(organizationId, userId, Role.DEVELOPER);
        Status current = lock(organizationId, projectId, divergenceId);
        String normalized = DivergenceWorkflow.validate(current, target, note);

        boolean closing = DivergenceWorkflow.isClosed(target);
        store.changeStatus(divergenceId, target, normalized, userId, closing);
        store.addEvent(divergenceId, userId, "STATUS_CHANGED", current, target, normalized);
        audit(organizationId, userId, "divergence.status_changed", divergenceId,
                Map.of("from", current.name(), "to", target.name()), ipAddress);
        return detail(find(organizationId, projectId, divergenceId), true);
    }

    /**
     * O responsável precisa ser membro DESTA organização (senão, um id de
     * outra empresa "vazaria" o nome dessa pessoa na tela) e poder agir
     * (DEVELOPER+): atribuir a quem não pode mudar o status não resolve nada.
     */
    @Transactional
    public DivergenceDetail assign(UUID organizationId, UUID userId, UUID projectId, UUID divergenceId,
                                   UUID assigneeId, String ipAddress) {
        access.require(organizationId, userId, Role.DEVELOPER);
        lock(organizationId, projectId, divergenceId);
        Row before = find(organizationId, projectId, divergenceId);
        if (Objects.equals(before.assigneeId(), assigneeId)) {
            return detail(before, true); // nada mudou: sem evento repetido no histórico
        }

        String assigneeName = null;
        if (assigneeId != null) {
            Membership membership = membershipRepository.findByOrganizationAndUser(organizationId, assigneeId)
                    .orElseThrow(() -> new BadRequestException("Essa pessoa não é membro da organização."));
            if (!membership.getRole().isAtLeast(Role.DEVELOPER)) {
                throw new BadRequestException("Só é possível atribuir a quem tem papel DEVELOPER ou superior "
                        + "(VIEWER não pode alterar a divergência).");
            }
            assigneeName = membership.getUser().getName();
        }
        store.changeAssignee(divergenceId, assigneeId);
        store.addEvent(divergenceId, userId, assigneeId == null ? "UNASSIGNED" : "ASSIGNED", null, null,
                assigneeId == null ? before.assigneeName() : assigneeName);

        Map<String, Object> details = new HashMap<>();
        details.put("assigneeUserId", assigneeId == null ? "none" : assigneeId.toString());
        audit(organizationId, userId, "divergence.assigned", divergenceId, details, ipAddress);
        return detail(find(organizationId, projectId, divergenceId), true);
    }

    /**
     * A gravidade padrão vem do tipo (DivergenceSync.severity), mas quem
     * conhece o negócio pode ajustar: um pedido ausente de R$ 10 mil é CRITICAL.
     * O motor não sobrescreve a gravidade depois (ele só a define ao criar).
     */
    @Transactional
    public DivergenceDetail changeSeverity(UUID organizationId, UUID userId, UUID projectId, UUID divergenceId,
                                           Severity severity, String ipAddress) {
        access.require(organizationId, userId, Role.DEVELOPER);
        lock(organizationId, projectId, divergenceId);
        Row before = find(organizationId, projectId, divergenceId);
        if (before.severity() == severity) {
            return detail(before, true);
        }
        store.changeSeverity(divergenceId, severity);
        store.addEvent(divergenceId, userId, "SEVERITY_CHANGED", null, null,
                before.severity() + " → " + severity);
        audit(organizationId, userId, "divergence.severity_changed", divergenceId,
                Map.of("from", before.severity().name(), "to", severity.name()), ipAddress);
        return detail(find(organizationId, projectId, divergenceId), true);
    }

    /** Comentário = evento no histórico. Sem auditoria: não muda o estado de nada. */
    @Transactional
    public DivergenceDetail comment(UUID organizationId, UUID userId, UUID projectId, UUID divergenceId,
                                    String note) {
        access.require(organizationId, userId, Role.DEVELOPER);
        find(organizationId, projectId, divergenceId);
        store.addEvent(divergenceId, userId, "COMMENTED", null, null, note.strip());
        return detail(find(organizationId, projectId, divergenceId), true);
    }

    // ----------------------------------------------------------------- apoio

    private boolean showValues(UUID organizationId, UUID userId) {
        return access.require(organizationId, userId, Role.VIEWER).getRole().isAtLeast(Role.DEVELOPER);
    }

    private Status lock(UUID organizationId, UUID projectId, UUID divergenceId) {
        return store.lockStatus(organizationId, projectId, divergenceId)
                .orElseThrow(() -> new NotFoundException("Divergência não encontrada."));
    }

    private Row find(UUID organizationId, UUID projectId, UUID divergenceId) {
        return store.find(organizationId, projectId, divergenceId)
                .orElseThrow(() -> new NotFoundException("Divergência não encontrada."));
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("assignee deve ser 'me', 'none' ou o id de um usuário.");
        }
    }

    private void audit(UUID organizationId, UUID userId, String action, UUID divergenceId,
                       Map<String, Object> details, String ipAddress) {
        auditService.record(new AuditEntry(organizationId, userId, action, "divergence", divergenceId, details,
                ipAddress));
    }

    private DivergenceDetail detail(Row row, boolean showValues) {
        List<EventView> events = store.events(row.id()).stream()
                .map(e -> new EventView(e.id(), e.action(), ref(e.actorId(), e.actorName()), e.fromStatus(),
                        e.toStatus(), e.note(), e.createdAt()))
                .toList();
        return new DivergenceDetail(view(row, showValues), row.resolutionNote(),
                ref(row.resolvedById(), row.resolvedByName()), row.resolvedAt(), row.lastRunId(), events);
    }

    static DivergenceView view(Row row, boolean showValues) {
        return new DivergenceView(row.id(), row.ruleId(), row.ruleName(), row.type(), row.severity(),
                row.recordKey(), row.field(), showValues ? row.leftValue() : null,
                showValues ? row.rightValue() : null, !showValues, row.message(), row.status(),
                ref(row.assigneeId(), row.assigneeName()), row.stillPresent(), row.firstSeenAt(), row.lastSeenAt(),
                row.clearedAt(), row.occurrenceCount());
    }

    private static UserRef ref(UUID id, String name) {
        return id == null ? null : new UserRef(id, name);
    }
}
