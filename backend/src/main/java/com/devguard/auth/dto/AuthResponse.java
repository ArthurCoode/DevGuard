package com.devguard.auth.dto;

/**
 * Resposta de cadastro/login. Segue o formato usado pelo OAuth2
 * (access_token / token_type / expires_in), que qualquer cliente HTTP entende.
 */
public record AuthResponse(
        String accessToken,
        String tokenType,
        long expiresIn
) {
}
