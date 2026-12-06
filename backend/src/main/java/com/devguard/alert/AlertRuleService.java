package com.devguard.alert;

import com.devguard.alert.AlertDtos.CreateRuleRequest;
import com.devguard.alert.AlertDtos.RuleView;
import com.devguard.alert.AlertDtos.UpdateRuleRequest;
import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Regras de alerta: ler = qualquer membro; criar/alterar/remover = ADMIN ou acima. */
@Service
public class AlertRuleService {

    private final AlertRuleRepository ruleRepository;
    private final ProjectRepository projectRepository;
    private final OrganizationAccess access;
    private final AuditService auditService;
    private final JdbcTemplate jdbc;

    public AlertRuleService(AlertRuleRepository ruleRepository, ProjectRepository projectRepository,
                            OrganizationAccess access, AuditService auditService, JdbcTemplate jdbc) {
        this.ruleRepository = ruleRepository;
        this.projectRepository = projectRepository;
        this.access = access;
        this.auditService = auditService;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<RuleView> list(UUID organizationId, UUID userId, UUID projectId) {
        access.require(organizationId, userId, Role.VIEWER);
        requireProject(organizationId, projectId);
        return ruleRepository.findAllByOrganizationIdAndProjectIdOrderByNameAsc(organizationId, projectId)
                .stream().map(RuleView::from).toList();
    }

    @Transactional
    public RuleView create(UUID organizationId, UUID userId, UUID projectId, CreateRuleRequest request,
                           String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        requireProject(organizationId, projectId);
        if (ruleRepository.existsByProjectIdAndName(projectId, request.name().trim())) {
            throw new ConflictException("Já existe uma regra de alerta com esse nome neste projeto.");
        }

        AlertRule rule = ruleRepository.save(new AlertRule(organizationId, projectId, request.name(),
                request.type(), request.threshold() == null ? 1 : request.threshold(), request.windowMinutes(),
                request.enabled() == null || request.enabled(), userId));
        audit(organizationId, userId, "alert_rule.created", rule, ipAddress);
        return RuleView.from(rule);
    }

    @Transactional
    public RuleView update(UUID organizationId, UUID userId, UUID projectId, UUID ruleId,
                           UpdateRuleRequest request, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        AlertRule rule = find(organizationId, projectId, ruleId);
        String newName = request.name().trim();
        if (!newName.equals(rule.getName()) && ruleRepository.existsByProjectIdAndName(projectId, newName)) {
            throw new ConflictException("Já existe uma regra de alerta com esse nome neste projeto.");
        }

        rule.update(newName, request.threshold() == null ? rule.getThreshold() : request.threshold(),
                request.windowMinutes(), request.enabled());
        ruleRepository.flush(); // aplica o @PreUpdate (updatedAt) antes de montar a resposta
        if (!rule.isEnabled()) {
            // Regra pausada não é mais avaliada pelo job; sem isto, um alerta
            // aberto ficaria "aberto para sempre" na tela.
            jdbc.update("UPDATE alerts SET status = 'RESOLVED', resolved_at = now() WHERE rule_id = ? AND status = 'OPEN'",
                    rule.getId());
        }
        audit(organizationId, userId, "alert_rule.updated", rule, ipAddress);
        return RuleView.from(rule);
    }

    /** Apagar a regra apaga o histórico de alertas dela (ON DELETE CASCADE). Para pausar, use enabled=false. */
    @Transactional
    public void delete(UUID organizationId, UUID userId, UUID projectId, UUID ruleId, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        AlertRule rule = find(organizationId, projectId, ruleId);
        ruleRepository.delete(rule);
        audit(organizationId, userId, "alert_rule.deleted", rule, ipAddress);
    }

    private void audit(UUID organizationId, UUID userId, String action, AlertRule rule, String ipAddress) {
        auditService.record(new AuditEntry(organizationId, userId, action, "alert_rule", rule.getId(),
                Map.of("name", rule.getName(), "type", rule.getType().name(),
                        "threshold", rule.getThreshold(), "windowMinutes", rule.getWindowMinutes()),
                ipAddress));
    }

    private AlertRule find(UUID organizationId, UUID projectId, UUID ruleId) {
        return ruleRepository.findByIdAndOrganizationIdAndProjectId(ruleId, organizationId, projectId)
                .orElseThrow(() -> new NotFoundException("Regra de alerta não encontrada."));
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }
}
