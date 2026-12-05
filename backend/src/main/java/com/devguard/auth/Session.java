package com.devguard.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Uma sessão de login (um dispositivo/navegador conectado).
 *
 * Aqui guardamos só o userId (UUID) em vez de um @ManyToOne User: a sessão
 * quase nunca precisa dos dados do usuário, e assim evitamos carregar a
 * entidade à toa. Escolha caso a caso: relacionamento quando você navega
 * por ele, id simples quando só precisa da referência.
 *
 * Repare que as regras (rotacionar, revogar, estar ativa) moram NA entidade,
 * não espalhadas pelos serviços. Isso deixa as regras testáveis sem banco.
 */
@Entity
@Table(name = "sessions")
public class Session {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "refresh_token_hash", nullable = false, length = 64)
    private String refreshTokenHash;

    @Column(name = "previous_refresh_token_hash", length = 64)
    private String previousRefreshTokenHash;

    @Column(name = "user_agent")
    private String userAgent;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_used_at", nullable = false)
    private Instant lastUsedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoked_reason", length = 40)
    private String revokedReason;

    protected Session() {
    }

    public Session(UUID userId, String refreshTokenHash, String userAgent, String ipAddress,
                   Instant now, Duration lifetime) {
        this.userId = userId;
        this.refreshTokenHash = refreshTokenHash;
        this.userAgent = truncate(userAgent, 255);
        this.ipAddress = ipAddress;
        this.createdAt = now;
        this.lastUsedAt = now;
        this.expiresAt = now.plus(lifetime);
    }

    public boolean isActive(Instant now) {
        return revokedAt == null && now.isBefore(expiresAt);
    }

    /** Troca o refresh token: o atual vira "anterior" e o novo passa a valer. */
    public void rotate(String newRefreshTokenHash, String ipAddress, Instant now) {
        this.previousRefreshTokenHash = this.refreshTokenHash;
        this.refreshTokenHash = newRefreshTokenHash;
        this.ipAddress = ipAddress;
        this.lastUsedAt = now;
    }

    public void revoke(String reason, Instant now) {
        if (revokedAt == null) {
            this.revokedAt = now;
            this.revokedReason = reason;
        }
    }

    /** A última rotação aconteceu há menos de {@code window}? */
    public boolean rotatedWithin(Duration window, Instant now) {
        return previousRefreshTokenHash != null && lastUsedAt.plus(window).isAfter(now);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getUserAgent() { return userAgent; }
    public String getIpAddress() { return ipAddress; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastUsedAt() { return lastUsedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public String getRevokedReason() { return revokedReason; }
}
