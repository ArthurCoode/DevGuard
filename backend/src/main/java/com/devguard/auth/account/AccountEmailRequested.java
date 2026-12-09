package com.devguard.auth.account;

import java.util.UUID;

/**
 * Evento interno: "mande um e-mail de conta para esta pessoa".
 *
 * O serviço publica; o AccountMailer escuta e envia DEPOIS do commit. Assim
 * nunca sai um e-mail com um token que o banco acabou não gravando (se a
 * transação falhar, o evento morre junto). E os testes leem o token daqui,
 * sem precisar de servidor de e-mail.
 *
 * O token viaja em texto só dentro da memória da aplicação, até virar link
 * no e-mail. No banco fica apenas o hash.
 */
public record AccountEmailRequested(UUID userId, String name, String email, AccountTokenPurpose purpose,
                                    String token) {

    /** toString sem o token: se alguém logar o evento por descuido, o segredo não vai junto. */
    @Override
    public String toString() {
        return "AccountEmailRequested[userId=" + userId + ", purpose=" + purpose + "]";
    }
}
