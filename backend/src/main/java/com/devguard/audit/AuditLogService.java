package com.devguard.audit;

import com.devguard.audit.AuditLogDtos.Actor;
import com.devguard.audit.AuditLogDtos.AuditLogView;
import com.devguard.audit.AuditLogDtos.Page;
import com.devguard.audit.AuditLogDtos.ProjectRef;
import com.devguard.audit.AuditLogRepository.Filter;
import com.devguard.audit.AuditLogRepository.Row;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Consulta do histórico de auditoria (spec 14.4): "quem fez o quê, quando".
 *
 * Só ADMIN e DONO leem. O histórico mostra e-mails de convidados e endereços
 * IP — informação que quem só consulta dados não precisa ver. Mesma regra
 * do resto do sistema: a permissão é checada AQUI, não só escondendo o menu.
 */
@Service
public class AuditLogService {

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 100;

    /**
     * Categorias aceitas no filtro (a parte antes do ponto em "project.created").
     * Lista fechada: um texto qualquer vindo da URL vira 400, e não uma
     * consulta que nunca acha nada (o usuário pensaria "não aconteceu nada").
     */
    static final Set<String> CATEGORIES = Set.of(
            "project", "environment", "api_key", "sequence", "alert_rule", "data_source",
            "integrity_rule", "divergence", "incident", "member", "invitation", "user");

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final OrganizationAccess access;
    private final AuditLogRepository repository;
    private final ObjectMapper objectMapper;

    public AuditLogService(OrganizationAccess access, AuditLogRepository repository, ObjectMapper objectMapper) {
        this.access = access;
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public record ListParams(Set<String> categories, UUID actorId, String cursor, Integer limit) {
    }

    @Transactional(readOnly = true)
    public Page<AuditLogView> list(UUID organizationId, UUID userId, ListParams params) {
        access.require(organizationId, userId, Role.ADMIN);

        List<String> categories = new ArrayList<>();
        if (params.categories() != null) {
            for (String category : params.categories()) {
                String normalized = category.trim();
                if (!CATEGORIES.contains(normalized)) {
                    throw new BadRequestException("Categoria desconhecida: '" + normalized + "'. Use uma de: "
                            + String.join(", ", CATEGORIES.stream().sorted().toList()) + ".");
                }
                categories.add(normalized);
            }
        }
        AuditCursor cursor = null;
        if (params.cursor() != null && !params.cursor().isBlank()) {
            cursor = AuditCursor.decode(params.cursor()).orElseThrow(() -> new BadRequestException("cursor inválido."));
        }
        int pageSize = params.limit() == null ? DEFAULT_LIMIT : Math.clamp(params.limit(), 1, MAX_LIMIT);

        // Pede UM a mais: se vier, existe próxima página (sem precisar de COUNT(*)).
        List<Row> rows = repository.list(organizationId, new Filter(categories, params.actorId(),
                cursor == null ? null : cursor.createdAt(),
                cursor == null ? null : cursor.id()), pageSize + 1);

        String next = null;
        if (rows.size() > pageSize) {
            rows = rows.subList(0, pageSize);
            Row last = rows.getLast();
            next = new AuditCursor(last.createdAt(), last.id()).encode();
        }
        return new Page<>(rows.stream().map(this::view).toList(), next);
    }

    private AuditLogView view(Row row) {
        return new AuditLogView(
                row.id(),
                row.createdAt(),
                row.action(),
                row.action().contains(".") ? row.action().substring(0, row.action().indexOf('.')) : row.action(),
                row.actorId() == null ? null : new Actor(row.actorId(), row.actorName(), row.actorEmail()),
                row.targetType(),
                row.targetId(),
                row.targetLabel(),
                row.projectId() == null ? null : new ProjectRef(row.projectId(), row.projectName()),
                details(row.metadata()),
                row.ipAddress());
    }

    /** O metadata é JSONB no banco; vira um mapa para sair como objeto JSON (e não como texto). */
    private Map<String, Object> details(String metadata) {
        if (metadata == null || metadata.isBlank()) {
            return Map.of();
        }
        return objectMapper.readValue(metadata, MAP);
    }
}
