package com.devguard.auth.account;

import java.time.Duration;

/**
 * Para que serve um token de conta — e quanto tempo ele vale.
 *
 * Por que prazos diferentes? O de senha é curto (30 min) porque é o mais
 * perigoso: quem tem o link troca a senha e entra na conta. O de e-mail só
 * confirma que a caixa de entrada é sua, então pode durar um dia inteiro
 * (a pessoa às vezes só abre o e-mail no dia seguinte).
 */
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
