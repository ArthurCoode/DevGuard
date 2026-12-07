package com.devguard.audit;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** O que a tela de auditoria recebe. */
public final class AuditLogDtos {

    private AuditLogDtos() {
    }

    /**
     * Uma linha do histórico: QUEM (actor) fez O QUÊ (action) em QUÊ (target), QUANDO e de ONDE (ip).
     *
     * targetLabel: um nome legível do alvo, montado no SQL (o nome do projeto,
     * "INC-7", o nome da pessoa...). Sem ele, a tela mostraria só um UUID.
     *
     * actor nulo: ação do sistema, ou a pessoa foi excluída (o registro fica,
     * a autoria some — ON DELETE SET NULL no banco).
     */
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
