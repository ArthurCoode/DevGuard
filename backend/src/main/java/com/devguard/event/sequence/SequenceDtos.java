package com.devguard.event.sequence;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class SequenceDtos {

    private SequenceDtos() {
    }

    /**
     * Exemplo:
     * {
     *   "name": "Venda",
     *   "steps": [
     *     {"event": "order.created"},                          <- gatilho (prazo ignorado: sempre 0)
     *     {"event": "payment.approved",    "withinSeconds": 120},
     *     {"event": "erp.invoice.created", "withinSeconds": 300}
     *   ]
     * }
     * "withinSeconds" conta a partir do gatilho, não da etapa anterior.
     */
    public record SequenceRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull @Size(min = 2, max = 20) List<@Valid @NotNull StepRequest> steps,
            Boolean enabled
    ) {
    }

    public record StepRequest(
            @NotBlank @Size(max = 200) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$",
                    message = "use apenas letras, números e . _ : - (ex.: order.created)") String event,
            @Min(0) @Max(604_800) Long withinSeconds
    ) {
    }

    public record StepView(int position, String event, long withinSeconds) {
    }

    public record SequenceView(UUID id, String name, boolean enabled, String triggerEvent,
                               List<StepView> steps, Instant createdAt, Instant updatedAt) {
        static SequenceView from(Sequence sequence) {
            return new SequenceView(sequence.getId(), sequence.getName(), sequence.isEnabled(),
                    sequence.getTriggerEvent(),
                    sequence.getSteps().stream()
                            .map(s -> new StepView(s.getPosition(), s.getEventName(), s.getMaxDelaySeconds()))
                            .toList(),
                    sequence.getCreatedAt(), sequence.getUpdatedAt());
        }
    }
}
