package com.devguard.incident;

import com.devguard.incident.IncidentCorrelator.Status;
import com.devguard.incident.IncidentWorkflow.Validated;
import com.devguard.integrity.run.DivergenceSync.Severity;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IncidentWorkflowTest {

    @Test
    void investigarEMitigarNaoExigemTexto() {
        assertNull(IncidentWorkflow.validate(Status.OPEN, Status.INVESTIGATING, null, null, null).note());
        assertEquals("Reiniciei o worker",
                IncidentWorkflow.validate(Status.INVESTIGATING, Status.MITIGATED, "  Reiniciei o worker ", null, null).note());
    }

    /** Resolver = entender a causa. Sem causa raiz e resumo, é só mitigar. */
    @Test
    void resolverExigeCausaRaizEResumo() {
        BadRequestException semCausa = assertThrows(BadRequestException.class,
                () -> IncidentWorkflow.validate(Status.MITIGATED, Status.RESOLVED, null, null, "Corrigido no ERP"));
        assertTrue(semCausa.getMessage().contains("causa raiz"));

        BadRequestException semResumo = assertThrows(BadRequestException.class,
                () -> IncidentWorkflow.validate(Status.MITIGATED, Status.RESOLVED, null, "Certificado expirou", "ok"));
        assertTrue(semResumo.getMessage().contains("o que foi feito"));

        Validated valid = IncidentWorkflow.validate(Status.MITIGATED, Status.RESOLVED, null,
                " Certificado do ERP expirou ", "Certificado renovado e alerta de validade criado");
        assertEquals("Certificado do ERP expirou", valid.rootCause());
    }

    @Test
    void mesmoStatusERecusadoEReabrirEPermitido() {
        assertThrows(BadRequestException.class, () -> IncidentWorkflow.validate(Status.OPEN, Status.OPEN, null, null, null));
        assertNull(IncidentWorkflow.validate(Status.RESOLVED, Status.INVESTIGATING, null, null, null).rootCause());
    }

    /** Formato do e-mail de abertura (sem banco e sem SMTP). */
    @Test
    void emailDeAberturaTrazNumeroGravidadeELink() {
        IncidentEmailNotifier notifier = new IncidentEmailNotifier(null, null, true, "alertas@devguard.local",
                "https://app.devguard.dev/");
        UUID org = UUID.randomUUID();
        UUID project = UUID.randomUUID();
        UUID incident = UUID.randomUUID();
        SimpleMailMessage message = notifier.buildMessage(new IncidentOpened(incident, org, project, 7,
                "3 registros novos que não batem em \"Pedidos x ERP\"", Severity.HIGH, Instant.parse("2026-12-07T21:00:00Z")),
                "Loja", "arthur@empresa.com");

        assertEquals("[DevGuard] INC-7 (HIGH) 3 registros novos que não batem em \"Pedidos x ERP\"", message.getSubject());
        assertTrue(message.getText().contains("Um incidente foi aberto em Loja."));
        assertTrue(message.getText().contains("07/12/2026 21:00 UTC"));
        // Barra final da URL configurada não pode virar "//" no link.
        assertTrue(message.getText().contains("https://app.devguard.dev/o/" + org + "/projects/" + project
                + "/incidents/" + incident));
    }
}
