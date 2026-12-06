package com.devguard.alert;

import com.devguard.alert.AlertPolicy.Type;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class AlertDtos {

    private AlertDtos() {
    }

    /**
     * Exemplos:
     *   {"name": "Vendas paradas", "type": "OPERATIONS_STALLED", "threshold": 1, "windowMinutes": 30}
     *   {"name": "Pico de falhas", "type": "FAILURE_SPIKE",      "threshold": 10, "windowMinutes": 5}
     *   {"name": "Integração caiu", "type": "NO_EVENTS",                          "windowMinutes": 15}
     */
    public record CreateRuleRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull Type type,
            @Min(1) @Max(1_000_000) Integer threshold,
            @NotNull @Min(1) @Max(1440) Integer windowMinutes,
            Boolean enabled
    ) {
    }

    /** O tipo não aparece aqui: não muda depois de criado. */
    public record UpdateRuleRequest(
            @NotBlank @Size(max = 120) String name,
            @Min(1) @Max(1_000_000) Integer threshold,
            @NotNull @Min(1) @Max(1440) Integer windowMinutes,
            @NotNull Boolean enabled
    ) {
    }

    public record RuleView(UUID id, String name, Type type, int threshold, int windowMinutes, boolean enabled,
                           Instant createdAt, Instant updatedAt) {
        static RuleView from(AlertRule rule) {
            return new RuleView(rule.getId(), rule.getName(), rule.getType(), rule.getThreshold(),
                    rule.getWindowMinutes(), rule.isEnabled(), rule.getCreatedAt(), rule.getUpdatedAt());
        }
    }

    public record AlertView(UUID id, UUID ruleId, String ruleName, String type, String status, String title,
                            Object details, Instant openedAt, Instant lastSeenAt, Instant resolvedAt,
                            int occurrenceCount) {
    }

    public record NotificationPreferences(@NotNull Boolean emailAlerts) {
    }
}
