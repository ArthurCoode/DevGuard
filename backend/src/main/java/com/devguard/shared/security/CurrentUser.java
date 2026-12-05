package com.devguard.shared.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/** Atalho para extrair o id do usuário ("sub") do JWT já validado. */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static UUID id(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
