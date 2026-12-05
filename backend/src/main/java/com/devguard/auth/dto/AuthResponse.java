package com.devguard.auth.dto;

/**
 * Resposta de cadastro/login/refresh. Segue o formato usado pelo OAuth2
 * (access_token / token_type / expires_in / refresh_token), que qualquer
 * cliente HTTP entende.
 *
 * O refreshToken só aparece AQUI, uma única vez. O banco guarda apenas o hash,
 * então nem a própria DevGuard consegue mostrá-lo de novo.
 */
public record AuthResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        String refreshToken
) {
}
