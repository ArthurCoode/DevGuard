package com.devguard.auth.dto;

/** O refreshToken só aparece nesta resposta: o banco guarda apenas o hash. */
public record AuthResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        String refreshToken
) {
}
