package com.devguard.auth;

import com.devguard.auth.dto.AuthResponse;
import com.devguard.config.JwtProperties;
import com.devguard.user.User;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/**
 * Emite o access token.
 *
 * Repare no que NÃO vai no token: a organização e o papel. Como um usuário
 * participa de várias organizações, a organização vem na URL de cada
 * requisição e o papel é consultado no banco. Assim, se um admin rebaixar
 * alguém de OWNER para VIEWER, a mudança vale na hora.
 *
 * O que vai: "sid", o id da sessão. É por ele que o SessionActiveValidator
 * consegue recusar tokens de sessões encerradas (logout).
 */
@Service
public class TokenService {

    private final JwtEncoder jwtEncoder;
    private final JwtProperties properties;

    public TokenService(JwtEncoder jwtEncoder, JwtProperties properties) {
        this.jwtEncoder = jwtEncoder;
        this.properties = properties;
    }

    public AuthResponse issueFor(User user, UUID sessionId, String refreshToken) {
        Instant now = Instant.now();

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .subject(user.getId().toString()) // "sub" = quem é o dono do token
                .issuedAt(now)
                .expiresAt(now.plus(properties.accessTokenTtl()))
                .claim("sid", sessionId.toString())
                .claim("email", user.getEmail())
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String accessToken = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();

        return new AuthResponse(accessToken, "Bearer", properties.accessTokenTtl().toSeconds(), refreshToken);
    }
}
