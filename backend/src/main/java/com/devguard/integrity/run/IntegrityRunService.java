package com.devguard.integrity.run;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.integrity.rule.IntegrityRuleRepository;
import com.devguard.integrity.rule.IntegrityRuleRepository.RuleRow;
import com.devguard.integrity.run.IntegrityRunDtos.RunView;
import com.devguard.integrity.run.IntegrityRunRepository.RunRow;
import com.devguard.integrity.run.IntegrityRunRepository.Trigger;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Sem @Transactional em runNow de propósito: o IntegrityRunner lê as fontes fora de transação. */
@Service
public class IntegrityRunService {

    static final int MAX_RUNS = 100;

    private final IntegrityRuleRepository ruleRepository;
    private final IntegrityRunRepository runRepository;
    private final IntegrityRunner runner;
    private final OrganizationAccess access;
    private final AuditService auditService;

    public IntegrityRunService(IntegrityRuleRepository ruleRepository, IntegrityRunRepository runRepository,
                               IntegrityRunner runner, OrganizationAccess access,
                               AuditService auditService) {
        this.ruleRepository = ruleRepository;
        this.runRepository = runRepository;
        this.runner = runner;
        this.access = access;
        this.auditService = auditService;
    }

    /** Síncrono por simplicidade: com o limite de linhas e o timeout de 30 s, cabe numa requisição. */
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

    private RuleRow rule(UUID organizationId, UUID projectId, UUID ruleId) {
        return ruleRepository.find(organizationId, projectId, ruleId)
                .orElseThrow(() -> new NotFoundException("Regra de integridade não encontrada."));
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
}
