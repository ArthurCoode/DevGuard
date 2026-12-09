package com.devguard.auth.account;

import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** O conteúdo dos e-mails de conta, sem Spring e sem SMTP. */
class AccountMailerTest {

    // Barra no fim de propósito: o link não pode sair com "//reset-password".
    private final AccountMailer mailer = new AccountMailer(null, true, "conta@devguard.local", "https://app.devguard.dev/");

    @Test
    void emailDeSenhaTemOLinkCertoEAvisaQueOsAparelhosCaem() {
        SimpleMailMessage message = mailer.buildMessage(new AccountEmailRequested(UUID.randomUUID(), "Arthur Marques",
                "arthur@x.dev", AccountTokenPurpose.PASSWORD_RESET, "tok_123-abc"));

        assertEquals("arthur@x.dev", message.getTo()[0]);
        assertTrue(message.getText().contains("https://app.devguard.dev/reset-password?token=tok_123-abc"));
        assertTrue(message.getText().startsWith("Olá, Arthur."));
        assertTrue(message.getText().contains("desconectados"));
    }

    @Test
    void emailDeConfirmacaoApontaParaVerifyEmail() {
        SimpleMailMessage message = mailer.buildMessage(new AccountEmailRequested(UUID.randomUUID(), "Maria",
                "maria@x.dev", AccountTokenPurpose.EMAIL_VERIFICATION, "tok_456"));

        assertTrue(message.getText().contains("https://app.devguard.dev/verify-email?token=tok_456"));
        assertEquals("[DevGuard] Confirme seu e-mail", message.getSubject());
    }

    @Test
    void oEventoNuncaMostraOTokenNoToString() {
        AccountEmailRequested event = new AccountEmailRequested(UUID.randomUUID(), "Arthur", "a@x.dev",
                AccountTokenPurpose.PASSWORD_RESET, "segredo-que-nao-pode-vazar");
        assertFalse(event.toString().contains("segredo-que-nao-pode-vazar"));
    }
}
