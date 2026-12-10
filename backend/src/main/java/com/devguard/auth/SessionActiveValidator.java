package com.devguard.auth;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Além da assinatura, cada requisição confere (pela chave primária) se a sessão ainda está ativa:
 * assim logout e revogação valem na hora, ao custo de uma consulta barata.
 */
@Component
public class SessionActiveValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error SESSION_INACTIVE = new OAuth2Error(
            OAuth2ErrorCodes.INVALID_TOKEN, "A sessão deste token foi encerrada ou expirou.", null);

    private final SessionRepository sessionRepository;

    public SessionActiveValidator(SessionRepository sessionRepository) {
        this.sessionRepository = sessionRepository;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        String sid = jwt.getClaimAsString("sid");
        if (sid == null) {
            return OAuth2TokenValidatorResult.failure(SESSION_INACTIVE);
        }
        UUID sessionId;
        try {
            sessionId = UUID.fromString(sid);
        } catch (IllegalArgumentException e) {
            return OAuth2TokenValidatorResult.failure(SESSION_INACTIVE);
        }
        boolean active = sessionRepository.existsByIdAndRevokedAtIsNullAndExpiresAtAfter(sessionId, Instant.now());
        return active ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(SESSION_INACTIVE);
    }
}
