package com.devguard.integrity.rule;

import com.devguard.integrity.rule.RuleSpec.ComparisonType;
import com.devguard.integrity.rule.ValueParsers.Transform;
import com.devguard.integrity.source.DataSourceRepository.SourceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class IntegrityRuleDtos {

    private IntegrityRuleDtos() {
    }

    /**
     * Exemplo (spec 7.3: pedidos do checkout x ERP):
     * {
     *   "name": "Pedidos pagos batem com o ERP",
     *   "left":  {"sourceId": "...", "table": "public.orders"},
     *   "right": {"sourceId": "..."},                       <- CSV: sem tabela
     *   "key":   {"left": "order_id", "right": "pedido_id"},
     *   "checks": {"missingInRight": true, "missingInLeft": false, "duplicates": true},
     *   "comparisons": [
     *     {"left": "total_amount", "right": "valor_total", "type": "NUMBER", "tolerance": 0.01},
     *     {"left": "payment_status", "right": "status_pagamento", "type": "STATUS",
     *      "statusMap": {"paid": "PAGO", "pending": "PENDENTE"}},
     *     {"left": "paid_at", "right": "data_pagamento", "type": "DATE", "toleranceMinutes": 60}
     *   ],
     *   "frequencyMinutes": 60
     * }
     * PUT recebe o mesmo corpo (a regra inteira).
     */
    public record RuleRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 1000) String description,
            @NotNull @Valid SideRequest left,
            @NotNull @Valid SideRequest right,
            @NotNull @Valid KeyRequest key,
            @Valid ChecksRequest checks,
            @Size(max = 30) List<@NotNull @Valid ComparisonRequest> comparisons,
            String timeZone,
            @NotNull @Min(5) @Max(10080) Integer frequencyMinutes,
            Boolean enabled
    ) {
    }

    public record SideRequest(@NotNull UUID sourceId, @Size(max = 200) String table) {
    }

    public record KeyRequest(@NotBlank @Size(max = 120) String left, @NotBlank @Size(max = 120) String right,
                             Transform transform) {
    }

    /** Padrões: ausente em B = sim; ausente em A = não; duplicidade = sim. */
    public record ChecksRequest(Boolean missingInRight, Boolean missingInLeft, Boolean duplicates) {
    }

    public record ComparisonRequest(
            @NotBlank @Size(max = 120) String left,
            @NotBlank @Size(max = 120) String right,
            @NotNull ComparisonType type,
            Transform transform,
            @DecimalMin("0") BigDecimal tolerance,
            @Min(0) @Max(525_600) Integer toleranceMinutes,
            @Size(max = 100) Map<String, String> statusMap
    ) {
    }

    public record SourceRef(UUID id, String name, SourceType type) {
    }

    public record SideView(SourceRef source, String table) {
    }

    public record RuleView(UUID id, String name, String description, SideView left, SideView right, RuleSpec spec,
                           int frequencyMinutes, boolean enabled, Instant nextRunAt, Instant lastRunAt,
                           Instant createdAt, Instant updatedAt) {
    }
}
