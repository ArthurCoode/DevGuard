package com.devguard.incident;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * E-mail quando um incidente ABRE. Mesmas decisões do AlertEmailNotifier
 * (AFTER_COMMIT, um e-mail por pessoa, falha só vai para o log, SMTP opcional),
 * e usa a MESMA preferência (emailAlerts) e o mesmo interruptor
 * (devguard.alerts.email.enabled): para quem recebe, incidente é um alerta
 * mais importante, não um canal separado para configurar.
 *
 * Diferença: o e-mail traz o LINK do incidente. Quem recebe às 3h da manhã
 * precisa chegar no contexto com um clique, não procurar no sistema.
 */
@Component
public class IncidentEmailNotifier {

    private static final Logger log = LoggerFactory.getLogger(IncidentEmailNotifier.class);

    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm 'UTC'").withZone(ZoneId.of("UTC"));

    private static final String RECIPIENTS_SQL = """
            SELECT u.email
            FROM memberships m
            JOIN users u ON u.id = m.user_id
            WHERE m.organization_id = ? AND m.email_alerts
            ORDER BY u.email
            """;

    private final JdbcTemplate jdbc;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final boolean enabled;
    private final String from;
    private final String appUrl;

    public IncidentEmailNotifier(JdbcTemplate jdbc, ObjectProvider<JavaMailSender> mailSender,
                                 @Value("${devguard.alerts.email.enabled:true}") boolean enabled,
                                 @Value("${devguard.alerts.email.from:alertas@devguard.local}") String from,
                                 @Value("${devguard.app-url:http://localhost:3090}") String appUrl) {
        this.jdbc = jdbc;
        this.mailSender = mailSender;
        this.enabled = enabled;
        this.from = from;
        this.appUrl = appUrl.endsWith("/") ? appUrl.substring(0, appUrl.length() - 1) : appUrl;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onIncidentOpened(IncidentOpened event) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (!enabled || sender == null) {
            log.info("E-mail de incidente desativado; INC-{} aberto: {}", event.number(), event.title());
            return;
        }
        try {
            String projectName = jdbc.queryForObject("SELECT name FROM projects WHERE id = ?", String.class,
                    event.projectId());
            List<String> recipients = jdbc.queryForList(RECIPIENTS_SQL, String.class, event.organizationId());
            for (String to : recipients) {
                try {
                    sender.send(buildMessage(event, projectName, to));
                } catch (RuntimeException e) {
                    log.warn("Falha ao enviar e-mail do INC-{} para {}: {}", event.number(), to, e.getMessage());
                }
            }
        } catch (RuntimeException e) {
            log.warn("Falha ao preparar e-mails do INC-{}: {}", event.number(), e.getMessage());
        }
    }

    SimpleMailMessage buildMessage(IncidentOpened event, String projectName, String to) {
        String link = appUrl + "/o/" + event.organizationId() + "/projects/" + event.projectId() + "/incidents/"
                + event.incidentId();
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject("[DevGuard] INC-" + event.number() + " (" + event.severity() + ") " + event.title());
        message.setText("""
                Um incidente foi aberto em %s.

                INC-%d · gravidade %s
                %s
                Aberto em: %s

                Abra o incidente para ver os sinais, o diagnóstico provável e o que conferir primeiro:
                %s

                — DevGuard
                Para não receber mais estes e-mails, desative "emailAlerts" nas suas
                preferências de notificação desta organização.
                """.formatted(projectName, event.number(), event.severity(), event.title(), WHEN.format(event.at()),
                link));
        return message;
    }
}
