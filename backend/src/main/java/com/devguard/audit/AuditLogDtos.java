package com.devguard.audit;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AuditLogDtos {

    private AuditLogDtos() {
    }

    /** actor nulo: ação do sistema ou usuário excluído (ON DELETE SET NULL). */
    public record AuditLogView(UUID id, Instant at, String action, String category, Actor actor,
                               String targetType, UUID targetId, String targetLabel,
                               ProjectRef project, Map<String, Object> details, String ipAddress) {
    }

    public record Actor(UUID id, String name, String email) {
    }

    public record ProjectRef(UUID id, String name) {
    }

    public record Page<T>(List<T> items, String nextCursor) {
    }
}
