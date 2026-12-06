package com.devguard.integrity.run;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.integrity.rule.IntegrityRuleRepository;
import com.devguard.integrity.rule.IntegrityRuleRepository.RuleRow;
import com.devguard.integrity.run.DivergenceRepository.DivergenceRow;
import com.devguard.integrity.run.DivergenceRepository.Filter;
import com.devguard.integrity.run.DivergenceSync.Status;
import com.devguard.integrity.run.IntegrityRunDtos.DivergenceView;
import com.devguard.integrity.run.IntegrityRunDtos.RunView;
import com.devguard.integrity.run.IntegrityRunRepository.RunRow;
import com.devguard.integrity.run.IntegrityRunRepository.Trigger;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Execuções e divergências pela API.
 *
 * Sem @Transactional em runNow de propósito: o IntegrityRunner controla as
 * próprias transações (leitura das fontes fora delas). Se este método abrisse
 * uma transação, ela ficaria aberta durante toda a leitura — exatamente o
 * que o runner evita.
 */
@Service
public class IntegrityRunService {

    static final int MAX_RUNS = 100;
    static final int MAX_DIVERGENCES = 200;

    private final IntegrityRuleRepository ruleRepository;
    private final IntegrityRunRepository runRepository;
    private final DivergenceRepository divergenceRepository;
    private final IntegrityRunner runner;
    private final ProjectRepository projectRepository;
    private final OrganizationAccess access;
    private final AuditService auditService;

    public IntegrityRunService(IntegrityRuleRepository ruleRepository, IntegrityRunRepository runRepository,
                               DivergenceRepository divergenceRepository, IntegrityRunner runner,
                               ProjectRepository projectRepository, OrganizationAccess access,
                               AuditService auditService) {
        this.ruleRepository = ruleRepository;
        this.runRepository = runRepository;
        this.divergenceRepository = divergenceRepository;
        this.runner = runner;
        this.projectRepository = projectRepository;
        this.access = access;
        this.auditService = auditService;
    }

    /**
     * "Executar agora" (ADMIN+): roda na hora e devolve o resultado.
     * Síncrono por simplicidade: com o limite de linhas e o timeout de 30 s
     * por consulta, uma execução cabe numa requisição HTTP. Se um dia passar
     * disso, vira assíncrono (devolve 202 + id da execução para acompanhar).
     */
    public RunView runNow(UUID organizationId, UUID userId, UUID projectId, UUID ruleId, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        RuleRow rule = rule(organizationId, projectId, ruleId);
        UUID runId = runRepository.start(rule, Trigger.MANUAL, userId)
                .orElseThrow(() -> new ConflictException("Esta regra já está em execução. Aguarde terminar."));
        auditService.record(new AuditEntry(organizationId, userId, "integrity_rule.run_requested", "integrity_rule",
                rule.id(), Map.of("name", rule.name()), ipAddress));
        runner.execute(runId, rule);
        return view(runRepository.find(runId).orElseThrow());
    }

    public List<RunView> runs(UUID organizationId, UUID userId, UUID projectId, UUID ruleId, Integer limit) {
        access.require(organizationId, userId, Role.VIEWER);
        rule(organizationId, projectId, ruleId);
        return runRepository.findByRule(ruleId, clamp(limit, 20, MAX_RUNS)).stream()
                .map(IntegrityRunService::view).toList();
    }

    /**
     * VIEWER vê QUE existe divergência (tipo, registro, campo, mensagem), mas
     * não os VALORES: eles vêm do banco do cliente e podem ser dado pessoal
     * ou financeiro (spec 14.2 — mínimo privilégio). DEVELOPER+ vê tudo.
     */
    public List<DivergenceView> divergences(UUID organizationId, UUID userId, UUID projectId, UUID ruleId,
                                            Status status, Boolean stillPresent, Integer limit) {
        Role role = access.require(organizationId, userId, Role.VIEWER).getRole();
        requireProject(organizationId, projectId);
        boolean showValues = role.isAtLeast(Role.DEVELOPER);
        List<DivergenceRow> rows = divergenceRepository.list(organizationId, projectId,
                new Filter(ruleId, status, stillPresent), clamp(limit, 50, MAX_DIVERGENCES));
        return rows.stream().map(row -> view(row, showValues)).toList();
    }

    // ----------------------------------------------------------------- apoio

    private RuleRow rule(UUID organizationId, UUID projectId, UUID ruleId) {
        return ruleRepository.find(organizationId, projectId, ruleId)
                .orElseThrow(() -> new NotFoundException("Regra de integridade não encontrada."));
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }

    private static int clamp(Integer value, int fallback, int max) {
        if (value == null || value < 1) {
            return fallback;
        }
        return Math.min(value, max);
    }

    static RunView view(RunRow row) {
        Long duration = row.finishedAt() == null ? null
                : Duration.between(row.startedAt(), row.finishedAt()).toMillis();
        return new RunView(row.id(), row.ruleId(), row.trigger(), row.status(), row.leftSourceLabel(),
                row.rightSourceLabel(), row.startedAt(), row.finishedAt(), duration, row.leftRows(), row.rightRows(),
                row.analyzed(), row.valid(), row.skipped(), row.divergences(), row.newDivergences(), row.reappeared(),
                row.cleared(), row.truncated(), row.error());
    }

    static DivergenceView view(DivergenceRow row, boolean showValues) {
        return new DivergenceView(row.id(), row.ruleId(), row.ruleName(), row.type(), row.severity(), row.recordKey(),
                row.field(), showValues ? row.leftValue() : null, showValues ? row.rightValue() : null, !showValues,
                row.message(), row.status(), row.assigneeUserId(), row.stillPresent(), row.firstSeenAt(),
                row.lastSeenAt(), row.clearedAt(), row.occurrenceCount());
    }
}
