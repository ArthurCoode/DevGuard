package com.devguard.alert;

import java.time.Instant;
import java.util.UUID;

/**
 * Evento INTERNO da aplicação (não confundir com os eventos que os clientes
 * enviam): "um alerta abriu" ou "um alerta foi resolvido".
 *
 * Quem avalia (o job) não sabe quem quer ser avisado; só publica o fato.
 * Quem avisa (e-mail hoje; Slack, webhook ou central de notificações amanhã)
 * só escuta. Para adicionar um canal novo, cria-se outro listener — o job
 * não muda. Isso é o padrão Observer/publish-subscribe dentro do Spring.
 */
public record AlertStateChanged(
        Transition transition,
        UUID alertId,
        UUID organizationId,
        UUID projectId,
        String projectName,
        String ruleName,
        AlertPolicy.Type type,
        String title,
        Instant at
) {
    public enum Transition { OPENED, RESOLVED }
}
