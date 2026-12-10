package com.devguard.auth.account;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** JdbcTemplate: o uso atômico do token é um UPDATE ... RETURNING, que a JPA não expressa bem. */
@Repository
public class AccountTokenRepository {

    private final JdbcTemplate jdbc;

    public AccountTokenRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID userId, AccountTokenPurpose purpose, String tokenHash, Instant expiresAt) {
        jdbc.update("INSERT INTO account_tokens (user_id, purpose, token_hash, expires_at) VALUES (?, ?, ?, ?)",
                userId, purpose.name(), tokenHash, Timestamp.from(expiresAt));
    }

    public int countSince(UUID userId, AccountTokenPurpose purpose, Instant since) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM account_tokens WHERE user_id = ? AND purpose = ? AND created_at > ?",
                Integer.class, userId, purpose.name(), Timestamp.from(since));
        return count == null ? 0 : count;
    }

    /** Um pedido novo invalida os anteriores: só o link mais recente funciona. */
    public void invalidateOpen(UUID userId, AccountTokenPurpose purpose) {
        jdbc.update("UPDATE account_tokens SET used_at = clock_timestamp() "
                + "WHERE user_id = ? AND purpose = ? AND used_at IS NULL", userId, purpose.name());
    }

    /** Marca como usado e devolve o dono numa instrução só: dois usos simultâneos do mesmo token nunca passam os dois. */
    public Optional<UUID> consume(String tokenHash, AccountTokenPurpose purpose) {
        return jdbc.query("""
                UPDATE account_tokens SET used_at = clock_timestamp()
                WHERE token_hash = ? AND purpose = ? AND used_at IS NULL AND expires_at > clock_timestamp()
                RETURNING user_id
                """, (rs, i) -> rs.getObject("user_id", UUID.class), tokenHash, purpose.name())
                .stream().findFirst();
    }
}
