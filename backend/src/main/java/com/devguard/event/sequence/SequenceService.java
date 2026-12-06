package com.devguard.event.sequence;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.event.sequence.Sequence.StepSpec;
import com.devguard.event.sequence.SequenceDtos.SequenceRequest;
import com.devguard.event.sequence.SequenceDtos.SequenceView;
import com.devguard.event.sequence.SequenceDtos.StepRequest;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Sequências esperadas: ler = qualquer membro; criar/alterar/remover = ADMIN
 * ou acima (é configuração de monitoramento do projeto, spec 3.4).
 */
@Service
public class SequenceService {

    /**
     * Quando uma sequência muda, as avaliações antigas deixam de valer. Em vez
     * de reavaliar tudo aqui (lento, dentro da requisição do usuário), só
     * marcamos as operações recentes como "não avaliadas" — o job cuida do
     * resto em segundo plano, no ritmo dele.
     */
    private static final String INVALIDATE_EVALUATIONS_SQL = """
            UPDATE operations
            SET evaluated_at = NULL, sequence_id = NULL, sequence_status = NULL, missing_step = NULL,
                late_steps = NULL, next_deadline_at = NULL
            WHERE project_id = ? AND last_event_at > now() - interval '7 days'
            """;

    private final SequenceRepository sequenceRepository;
    private final ProjectRepository projectRepository;
    private final OrganizationAccess access;
    private final AuditService auditService;
    private final JdbcTemplate jdbc;

    public SequenceService(SequenceRepository sequenceRepository, ProjectRepository projectRepository,
                           OrganizationAccess access, AuditService auditService, JdbcTemplate jdbc) {
        this.sequenceRepository = sequenceRepository;
        this.projectRepository = projectRepository;
        this.access = access;
        this.auditService = auditService;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<SequenceView> list(UUID organizationId, UUID userId, UUID projectId) {
        access.require(organizationId, userId, Role.VIEWER);
        requireProject(organizationId, projectId);
        return sequenceRepository.findAllByOrganizationIdAndProjectIdOrderByNameAsc(organizationId, projectId)
                .stream().map(SequenceView::from).toList();
    }

    @Transactional(readOnly = true)
    public SequenceView get(UUID organizationId, UUID userId, UUID projectId, UUID sequenceId) {
        access.require(organizationId, userId, Role.VIEWER);
        return SequenceView.from(find(organizationId, projectId, sequenceId));
    }

    @Transactional
    public SequenceView create(UUID organizationId, UUID userId, UUID projectId, SequenceRequest request,
                               String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        requireProject(organizationId, projectId);
        List<StepSpec> steps = toSpecs(request.steps());

        if (sequenceRepository.existsByProjectIdAndName(projectId, request.name().trim())) {
            throw new ConflictException("Já existe uma sequência com esse nome neste projeto.");
        }
        ensureTriggerIsFree(projectId, steps.getFirst().eventName(), null);

        Sequence sequence = sequenceRepository.save(new Sequence(organizationId, projectId, request.name(),
                request.enabled() == null || request.enabled(), steps));
        afterChange(organizationId, userId, projectId, "sequence.created", sequence, ipAddress);
        return SequenceView.from(sequence);
    }

    @Transactional
    public SequenceView update(UUID organizationId, UUID userId, UUID projectId, UUID sequenceId,
                               SequenceRequest request, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        Sequence sequence = find(organizationId, projectId, sequenceId);
        List<StepSpec> steps = toSpecs(request.steps());

        String newName = request.name().trim();
        if (!newName.equals(sequence.getName()) && sequenceRepository.existsByProjectIdAndName(projectId, newName)) {
            throw new ConflictException("Já existe uma sequência com esse nome neste projeto.");
        }
        ensureTriggerIsFree(projectId, steps.getFirst().eventName(), sequence);

        sequence.rename(newName);
        sequence.replaceSteps(steps);
        if (request.enabled() != null) {
            sequence.setEnabled(request.enabled());
        }
        // flush para o UPDATE/INSERT/DELETE acontecerem antes da invalidação via JDBC
        // (mesma lição da auditoria: JDBC não enxerga o que está só na memória do Hibernate).
        sequenceRepository.flush();
        afterChange(organizationId, userId, projectId, "sequence.updated", sequence, ipAddress);
        return SequenceView.from(sequence);
    }

    @Transactional
    public void delete(UUID organizationId, UUID userId, UUID projectId, UUID sequenceId, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        Sequence sequence = find(organizationId, projectId, sequenceId);
        sequenceRepository.delete(sequence);
        sequenceRepository.flush();
        afterChange(organizationId, userId, projectId, "sequence.deleted", sequence, ipAddress);
    }

    /** Validações que o Bean Validation não expressa: nomes repetidos dentro da sequência. */
    private static List<StepSpec> toSpecs(List<StepRequest> steps) {
        Set<String> seen = new HashSet<>();
        for (StepRequest step : steps) {
            if (!seen.add(step.event().trim())) {
                throw new BadRequestException("O evento '" + step.event().trim()
                        + "' aparece mais de uma vez na sequência.");
            }
        }
        return steps.stream()
                .map(s -> new StepSpec(s.event(), s.withinSeconds() == null ? 0 : s.withinSeconds()))
                .toList();
    }

    /** Dois gatilhos iguais tornariam ambíguo a qual sequência uma operação pertence. */
    private void ensureTriggerIsFree(UUID projectId, String trigger, Sequence current) {
        boolean sameAsCurrent = current != null && current.getTriggerEvent().equals(trigger.trim());
        if (!sameAsCurrent && sequenceRepository.existsByProjectIdAndTriggerEvent(projectId, trigger.trim())) {
            throw new ConflictException("Já existe uma sequência neste projeto que começa com '"
                    + trigger.trim() + "'. Cada evento gatilho pode iniciar só uma sequência.");
        }
    }

    private void afterChange(UUID organizationId, UUID userId, UUID projectId, String action, Sequence sequence,
                             String ipAddress) {
        jdbc.update(INVALIDATE_EVALUATIONS_SQL, projectId);
        auditService.record(new AuditEntry(organizationId, userId, action, "sequence", sequence.getId(),
                Map.of("name", sequence.getName(), "trigger", sequence.getTriggerEvent()), ipAddress));
    }

    private Sequence find(UUID organizationId, UUID projectId, UUID sequenceId) {
        return sequenceRepository.findByIdAndOrganizationIdAndProjectId(sequenceId, organizationId, projectId)
                .orElseThrow(() -> new NotFoundException("Sequência não encontrada."));
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }
}
