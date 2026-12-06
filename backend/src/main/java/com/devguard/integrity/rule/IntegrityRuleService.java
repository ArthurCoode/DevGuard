package com.devguard.integrity.rule;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.integrity.rule.IntegrityRuleDtos.ChecksRequest;
import com.devguard.integrity.rule.IntegrityRuleDtos.ComparisonRequest;
import com.devguard.integrity.rule.IntegrityRuleDtos.RuleRequest;
import com.devguard.integrity.rule.IntegrityRuleDtos.RuleView;
import com.devguard.integrity.rule.IntegrityRuleDtos.SideRequest;
import com.devguard.integrity.rule.IntegrityRuleDtos.SideView;
import com.devguard.integrity.rule.IntegrityRuleDtos.SourceRef;
import com.devguard.integrity.rule.IntegrityRuleRepository.RuleData;
import com.devguard.integrity.rule.IntegrityRuleRepository.RuleRow;
import com.devguard.integrity.rule.RuleSpec.Checks;
import com.devguard.integrity.rule.RuleSpec.Comparison;
import com.devguard.integrity.rule.RuleSpec.ComparisonType;
import com.devguard.integrity.rule.RuleSpec.KeyMapping;
import com.devguard.integrity.rule.ValueParsers.Transform;
import com.devguard.integrity.source.DataSourceRepository;
import com.devguard.integrity.source.DataSourceRepository.SourceRow;
import com.devguard.integrity.source.DataSourceRepository.SourceType;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Regras de integridade (spec 7.4). Ler: qualquer membro. Alterar: ADMIN+.
 *
 * A maior parte deste serviço é VALIDAÇÃO. Uma regra mal configurada só
 * seria descoberta quando o job rodasse — de madrugada, sem ninguém olhando.
 * Barrar o erro na hora de salvar, com uma mensagem clara, é muito melhor.
 */
@Service
public class IntegrityRuleService {

    public static final String DEFAULT_TIME_ZONE = "America/Sao_Paulo";

    /** "schema.tabela" — só identificadores simples (a etapa 2.3 monta o SELECT com eles). */
    private static final Pattern TABLE = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*\\.[A-Za-z_][A-Za-z0-9_$]*$");
    /** Coluna do PostgreSQL: identificador simples (sem espaço, aspas ou ponto e vírgula). */
    private static final Pattern PG_COLUMN = Pattern.compile("^[A-Za-z_][A-Za-z0-9_$]*$");

    private final IntegrityRuleRepository repository;
    private final DataSourceRepository sourceRepository;
    private final ProjectRepository projectRepository;
    private final OrganizationAccess access;
    private final AuditService auditService;

    public IntegrityRuleService(IntegrityRuleRepository repository, DataSourceRepository sourceRepository,
                                ProjectRepository projectRepository, OrganizationAccess access,
                                AuditService auditService) {
        this.repository = repository;
        this.sourceRepository = sourceRepository;
        this.projectRepository = projectRepository;
        this.access = access;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<RuleView> list(UUID organizationId, UUID userId, UUID projectId) {
        access.require(organizationId, userId, Role.VIEWER);
        requireProject(organizationId, projectId);
        return repository.findAll(organizationId, projectId).stream().map(IntegrityRuleService::view).toList();
    }

    @Transactional(readOnly = true)
    public RuleView get(UUID organizationId, UUID userId, UUID projectId, UUID ruleId) {
        access.require(organizationId, userId, Role.VIEWER);
        return view(find(organizationId, projectId, ruleId));
    }

    @Transactional
    public RuleView create(UUID organizationId, UUID userId, UUID projectId, RuleRequest request, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        requireProject(organizationId, projectId);
        RuleData data = validate(organizationId, projectId, request);
        UUID id;
        try {
            id = repository.insert(organizationId, projectId, data, userId);
        } catch (DuplicateKeyException e) {
            throw duplicateName();
        }
        RuleRow row = find(organizationId, projectId, id);
        audit(organizationId, userId, "integrity_rule.created", row, ipAddress);
        return view(row);
    }

    @Transactional
    public RuleView update(UUID organizationId, UUID userId, UUID projectId, UUID ruleId, RuleRequest request,
                           String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        find(organizationId, projectId, ruleId);
        RuleData data = validate(organizationId, projectId, request);
        try {
            repository.update(organizationId, ruleId, data);
        } catch (DuplicateKeyException e) {
            throw duplicateName();
        }
        RuleRow row = find(organizationId, projectId, ruleId);
        audit(organizationId, userId, "integrity_rule.updated", row, ipAddress);
        return view(row);
    }

    @Transactional
    public void delete(UUID organizationId, UUID userId, UUID projectId, UUID ruleId, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        RuleRow row = find(organizationId, projectId, ruleId);
        repository.delete(organizationId, ruleId);
        audit(organizationId, userId, "integrity_rule.deleted", row, ipAddress);
    }

    // ------------------------------------------------------------ validação

    /** Junta TODOS os problemas e devolve de uma vez: o usuário corrige tudo numa rodada. */
    RuleData validate(UUID organizationId, UUID projectId, RuleRequest request) {
        List<String> errors = new ArrayList<>();

        SourceRow left = source(organizationId, projectId, request.left(), "A", errors);
        SourceRow right = source(organizationId, projectId, request.right(), "B", errors);
        String leftTable = table(left, request.left(), "A", errors);
        String rightTable = table(right, request.right(), "B", errors);
        if (left != null && right != null && left.id().equals(right.id()) && Objects.equals(leftTable, rightTable)) {
            errors.add("As fontes A e B são iguais: escolha outra fonte ou outra tabela.");
        }

        ChecksRequest checks = request.checks();
        Checks resolvedChecks = new Checks(
                checks == null || checks.missingInRight() == null || checks.missingInRight(),
                checks != null && Boolean.TRUE.equals(checks.missingInLeft()),
                checks == null || checks.duplicates() == null || checks.duplicates());
        List<ComparisonRequest> comparisons = request.comparisons() == null ? List.of() : request.comparisons();
        if (comparisons.isEmpty() && !resolvedChecks.missingInRight() && !resolvedChecks.missingInLeft()
                && !resolvedChecks.duplicates()) {
            errors.add("A regra não verifica nada: ligue uma checagem ou adicione uma comparação de campos.");
        }

        // Campos citados em cada lado (para conferir com as colunas do CSV).
        Set<String> leftFields = new LinkedHashSet<>();
        Set<String> rightFields = new LinkedHashSet<>();
        leftFields.add(request.key().left().trim());
        rightFields.add(request.key().right().trim());

        List<Comparison> resolved = new ArrayList<>();
        for (int i = 0; i < comparisons.size(); i++) {
            ComparisonRequest c = comparisons.get(i);
            String label = "Comparação " + (i + 1) + " (" + c.left() + " ↔ " + c.right() + ")";
            leftFields.add(c.left().trim());
            rightFields.add(c.right().trim());
            if (c.type() == ComparisonType.STATUS && c.statusMap() != null) {
                for (Map.Entry<String, String> entry : c.statusMap().entrySet()) {
                    if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null || entry.getValue().isBlank()) {
                        errors.add(label + ": o mapa de status não pode ter valores vazios.");
                        break;
                    }
                }
            }
            if (c.tolerance() != null && c.type() != ComparisonType.NUMBER) {
                errors.add(label + ": \"tolerance\" só vale para NUMBER (para datas, use toleranceMinutes).");
            }
            if (c.toleranceMinutes() != null && c.type() != ComparisonType.DATE) {
                errors.add(label + ": \"toleranceMinutes\" só vale para DATE.");
            }
            if (c.statusMap() != null && c.type() != ComparisonType.STATUS) {
                errors.add(label + ": \"statusMap\" só vale para STATUS.");
            }
            resolved.add(new Comparison(c.left().trim(), c.right().trim(), c.type(),
                    c.transform() == null ? Transform.NONE : c.transform(), c.tolerance(), c.toleranceMinutes(),
                    c.statusMap()));
        }

        checkFields(left, leftFields, "A", errors);
        checkFields(right, rightFields, "B", errors);

        String timeZone = request.timeZone() == null || request.timeZone().isBlank()
                ? DEFAULT_TIME_ZONE : request.timeZone().trim();
        try {
            ZoneId.of(timeZone);
        } catch (DateTimeException e) {
            errors.add("Fuso horário inválido: '" + timeZone + "' (ex.: America/Sao_Paulo).");
        }

        if (!errors.isEmpty()) {
            throw new BadRequestException(String.join(" ", errors));
        }

        RuleSpec spec = new RuleSpec(
                new KeyMapping(request.key().left().trim(), request.key().right().trim(),
                        request.key().transform() == null ? Transform.NONE : request.key().transform()),
                resolvedChecks, List.copyOf(resolved), timeZone);
        return new RuleData(request.name().trim(),
                request.description() == null || request.description().isBlank() ? null : request.description().trim(),
                left.id(), leftTable, right.id(), rightTable, spec, request.frequencyMinutes(),
                request.enabled() == null || request.enabled());
    }

    private SourceRow source(UUID organizationId, UUID projectId, SideRequest side, String name, List<String> errors) {
        return sourceRepository.find(organizationId, projectId, side.sourceId()).orElseGet(() -> {
            errors.add("Fonte " + name + " não encontrada neste projeto.");
            return null;
        });
    }

    /** PostgreSQL precisa de tabela; CSV não pode ter (o arquivo já É a tabela). */
    private static String table(SourceRow source, SideRequest side, String name, List<String> errors) {
        if (source == null) {
            return null;
        }
        String table = side.table() == null || side.table().isBlank() ? null : side.table().trim();
        if (source.type() == SourceType.POSTGRESQL) {
            if (table == null) {
                errors.add("Fonte " + name + " é PostgreSQL: informe a tabela no formato schema.tabela (ex.: public.orders).");
            } else if (!TABLE.matcher(table).matches()) {
                errors.add("Fonte " + name + ": tabela inválida '" + table + "'. Use schema.tabela (ex.: public.orders).");
            }
        } else if (table != null) {
            errors.add("Fonte " + name + " é um CSV: não informe tabela.");
        }
        return table;
    }

    /**
     * CSV: sabemos as colunas (foram lidas na importação), então conferimos já.
     * PostgreSQL: só o formato aqui; a existência da coluna é conferida quando
     * a verificação roda (precisaria conectar no banco do cliente para saber).
     */
    private static void checkFields(SourceRow source, Set<String> fields, String name, List<String> errors) {
        if (source == null) {
            return;
        }
        if (source.type() == SourceType.CSV) {
            List<String> missing = fields.stream()
                    .filter(field -> source.columns() == null || !source.columns().contains(field)).toList();
            if (!missing.isEmpty()) {
                errors.add("Fonte " + name + " (CSV) não tem a(s) coluna(s): " + String.join(", ", missing)
                        + ". Colunas disponíveis: " + String.join(", ", source.columns() == null ? List.of() : source.columns()) + ".");
            }
        } else {
            List<String> invalid = fields.stream().filter(field -> !PG_COLUMN.matcher(field).matches()).toList();
            if (!invalid.isEmpty()) {
                errors.add("Fonte " + name + ": nome(s) de coluna inválido(s) para PostgreSQL: " + String.join(", ", invalid) + ".");
            }
        }
    }

    // ----------------------------------------------------------------- apoio

    private RuleRow find(UUID organizationId, UUID projectId, UUID ruleId) {
        return repository.find(organizationId, projectId, ruleId)
                .orElseThrow(() -> new NotFoundException("Regra de integridade não encontrada."));
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }

    private void audit(UUID organizationId, UUID userId, String action, RuleRow row, String ipAddress) {
        auditService.record(new AuditEntry(organizationId, userId, action, "integrity_rule", row.id(),
                Map.of("name", row.name(), "leftSource", row.leftSourceName(), "rightSource", row.rightSourceName(),
                        "comparisons", row.spec().comparisons().size(), "enabled", row.enabled()),
                ipAddress));
    }

    private static ConflictException duplicateName() {
        return new ConflictException("Já existe uma regra de integridade com esse nome neste projeto.");
    }

    static RuleView view(RuleRow row) {
        return new RuleView(row.id(), row.name(), row.description(),
                new SideView(new SourceRef(row.leftSourceId(), row.leftSourceName(), row.leftSourceType()), row.leftTable()),
                new SideView(new SourceRef(row.rightSourceId(), row.rightSourceName(), row.rightSourceType()), row.rightTable()),
                row.spec(), row.frequencyMinutes(), row.enabled(), row.nextRunAt(), row.lastRunAt(),
                row.createdAt(), row.updatedAt());
    }
}
