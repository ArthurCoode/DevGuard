package com.devguard.auth.account;

import java.time.Duration;

/** Senha: prazo curto, porque quem tem o link entra na conta. E-mail: um dia, porque só confirma a caixa de entrada. */
public enum AccountTokenPurpose {

    PASSWORD_RESET(Duration.ofMinutes(30)),
    EMAIL_VERIFICATION(Duration.ofHours(24));

    private final Duration ttl;

    AccountTokenPurpose(Duration ttl) {
        this.ttl = ttl;
    }

    public Duration ttl() {
        return ttl;
    }
}
