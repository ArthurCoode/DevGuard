package com.devguard.alert;

import com.devguard.alert.AlertStateChanged.Transition;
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
import java.util.UUID;

/**
 * E-mail só depois do commit: rollback não gera e-mail e um SMTP lento não segura a transação.
 * Falha de envio só vai para o log. Um e-mail por destinatário, para não expor endereços.
 * ObjectProvider: sem SMTP configurado, a aplicação sobe e só registra no log.
 */
@Component
public class AlertEmailNotifier {

    private static final Logger log = LoggerFactory.getLogger(AlertEmailNotifier.class);

    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'UTC'").withZone(ZoneId.of("UTC"));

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

    public AlertEmailNotifier(JdbcTemplate jdbc, ObjectProvider<JavaMailSender> mailSender,
                              @Value("${devguard.alerts.email.enabled:true}") boolean enabled,
                              @Value("${devguard.alerts.email.from:alertas@devguard.local}") String from) {
        this.jdbc = jdbc;
        this.mailSender = mailSender;
        this.enabled = enabled;
        this.from = from;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAlertStateChanged(AlertStateChanged event) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (!enabled || sender == null) {
            log.info("E-mail de alerta desativado; alerta {} {}: {}", event.alertId(), event.transition(),
                    event.title());
            return;
        }

        List<String> recipients = recipients(event.organizationId());
        for (String to : recipients) {
            try {
                sender.send(buildMessage(event, to));
            } catch (RuntimeException e) {
                log.warn("Falha ao enviar e-mail do alerta {} para {}: {}", event.alertId(), to, e.getMessage());
            }
        }
    }

    List<String> recipients(UUID organizationId) {
        return jdbc.queryForList(RECIPIENTS_SQL, String.class, organizationId);
    }

    SimpleMailMessage buildMessage(AlertStateChanged event, String to) {
        boolean opened = event.transition() == Transition.OPENED;
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject((opened ? "[DevGuard] Alerta: " : "[DevGuard] Resolvido: ") + event.title());
        message.setText("""
                %s

                Projeto: %s
                Regra:   %s (%s)
                %s em:   %s

                %s

                — DevGuard
                Para não receber mais estes e-mails, desative "emailAlerts" nas suas
                preferências de notificação desta organização.
                """.formatted(
                event.title(),
                event.projectName(),
                event.ruleName(), event.type(),
                opened ? "Aberto" : "Resolvido", WHEN.format(event.at()),
                opened ? "O problema está acontecendo agora. Você receberá outro e-mail quando ele for resolvido."
                        : "O problema não foi mais detectado na última avaliação."));
        return message;
    }
}
