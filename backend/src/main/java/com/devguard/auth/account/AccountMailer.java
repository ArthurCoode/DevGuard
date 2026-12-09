package com.devguard.auth.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Envia os e-mails de conta (redefinir senha, confirmar e-mail).
 *
 * Mesmas decisões dos outros e-mails da DevGuard: só depois do commit
 * (AFTER_COMMIT), SMTP opcional (ObjectProvider) e falha de envio só vai
 * para o log — nunca derruba a requisição.
 *
 * DIFERENÇA IMPORTANTE: o envio roda numa thread VIRTUAL separada. No
 * "esqueci a senha", a resposta precisa demorar o mesmo tempo exista o
 * e-mail ou não. Se a requisição esperasse o SMTP (centenas de ms), medir o
 * tempo de resposta revelaria quais e-mails têm conta. Thread virtual (Java
 * 21+) é barata: criar uma por e-mail não custa quase nada.
 *
 * NUNCA logamos o link: ele é uma credencial (quem tem o link troca a senha).
 * Em desenvolvimento, os e-mails caem no Mailpit (compose.yaml), com página web.
 */
@Component
public class AccountMailer {

    private static final Logger log = LoggerFactory.getLogger(AccountMailer.class);

    private final ObjectProvider<JavaMailSender> mailSender;
    private final boolean enabled;
    private final String from;
    private final String appUrl;

    public AccountMailer(ObjectProvider<JavaMailSender> mailSender,
                         @Value("${devguard.account.email.enabled:true}") boolean enabled,
                         @Value("${devguard.account.email.from:conta@devguard.local}") String from,
                         @Value("${devguard.app-url:http://localhost:3090}") String appUrl) {
        this.mailSender = mailSender;
        this.enabled = enabled;
        this.from = from;
        this.appUrl = appUrl.endsWith("/") ? appUrl.substring(0, appUrl.length() - 1) : appUrl;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAccountEmailRequested(AccountEmailRequested event) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (!enabled || sender == null) {
            log.info("E-mail de conta desativado; {} não enviado para o usuário {}", event.purpose(), event.userId());
            return;
        }
        SimpleMailMessage message = buildMessage(event);
        Thread.ofVirtual().name("account-mail-" + event.userId()).start(() -> {
            try {
                sender.send(message);
            } catch (RuntimeException e) {
                log.warn("Falha ao enviar e-mail de conta ({}) para o usuário {}: {}", event.purpose(), event.userId(),
                        e.getMessage());
            }
        });
    }

    SimpleMailMessage buildMessage(AccountEmailRequested event) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(event.email());
        String firstName = event.name().trim().split("\\s+")[0];
        if (event.purpose() == AccountTokenPurpose.PASSWORD_RESET) {
            message.setSubject("[DevGuard] Redefinir sua senha");
            message.setText("""
                    Olá, %s.

                    Recebemos um pedido para redefinir a senha da sua conta na DevGuard.
                    Para escolher uma senha nova, abra o link abaixo (ele vale por 30 minutos e funciona uma vez só):

                    %s

                    Ao trocar a senha, todos os aparelhos conectados à sua conta serão desconectados.

                    Não foi você? Pode ignorar este e-mail: sua senha continua a mesma.

                    — DevGuard
                    """.formatted(firstName, appUrl + "/reset-password?token=" + event.token()));
        } else {
            message.setSubject("[DevGuard] Confirme seu e-mail");
            message.setText("""
                    Olá, %s.

                    Para confirmar que este e-mail é seu, abra o link abaixo (ele vale por 24 horas):

                    %s

                    Não criou uma conta na DevGuard? Pode ignorar este e-mail.

                    — DevGuard
                    """.formatted(firstName, appUrl + "/verify-email?token=" + event.token()));
        }
        return message;
    }
}
