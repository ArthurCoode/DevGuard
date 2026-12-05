package com.devguard.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corpo do POST /api/auth/register (spec 3.1).
 *
 * Senha com no máximo 72 caracteres: o BCrypt só considera os primeiros
 * 72 BYTES da senha. Acima disso, o Spring Security rejeita a senha em vez
 * de truncá-la em silêncio, então limitamos já na validação.
 */
public record RegisterRequest(
        @NotBlank @Size(max = 120) String name,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(min = 8, max = 72) String password,
        @NotBlank @Size(max = 120) String organizationName
) {
}
