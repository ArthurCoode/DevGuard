package com.devguard.auth.account;

import java.util.UUID;

/** Enviado só depois do commit: nunca sai e-mail com um token que não foi gravado. */
public record AccountEmailRequested(UUID userId, String name, String email, AccountTokenPurpose purpose,
                                    String token) {

    /** toString sem o token: se alguém logar o evento por descuido, o segredo não vai junto. */
    @Override
    public String toString() {
        return "AccountEmailRequested[userId=" + userId + ", purpose=" + purpose + "]";
    }
}
