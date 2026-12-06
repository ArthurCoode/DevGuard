package com.devguard.alert;

import com.devguard.alert.AlertStateChanged.Transition;
import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Formato do e-mail (teste de unidade: sem banco e sem servidor SMTP). */
class AlertEmailNotifierTest {

    private final AlertEmailNotifier notifier = new AlertEmailNotifier(null, null, true, "alertas@devguard.local");

    @Test
    void emailDeAberturaTemAssuntoDeAlertaEOsDadosDaRegra() {
        SimpleMailMessage message = notifier.buildMessage(event(Transition.OPENED), "arthur@empresa.com");

        assertThat(message.getSubject()).isEqualTo("[DevGuard] Alerta: 1 operação parada em Loja nos últimos 30 minutos");
        assertThat(message.getTo()).containsExactly("arthur@empresa.com");
        assertThat(message.getFrom()).isEqualTo("alertas@devguard.local");
        assertThat(message.getText())
                .contains("Projeto: Loja")
                .contains("Vendas paradas (OPERATIONS_STALLED)")
                .contains("Aberto em:")
                .contains("06/12/2026 12:00:00 UTC");
    }

    @Test
    void emailDeResolucaoTemAssuntoDeResolvido() {
        SimpleMailMessage message = notifier.buildMessage(event(Transition.RESOLVED), "arthur@empresa.com");

        assertThat(message.getSubject()).startsWith("[DevGuard] Resolvido: ");
        assertThat(message.getText()).contains("Resolvido em:");
    }

    private static AlertStateChanged event(Transition transition) {
        return new AlertStateChanged(transition, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "Loja",
                "Vendas paradas", AlertPolicy.Type.OPERATIONS_STALLED,
                "1 operação parada em Loja nos últimos 30 minutos", Instant.parse("2026-12-06T12:00:00Z"));
    }
}
