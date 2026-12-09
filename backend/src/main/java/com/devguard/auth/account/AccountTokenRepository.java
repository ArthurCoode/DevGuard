package com.devguard.auth.account;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Acesso à tabela account_tokens (V13). JdbcTemplate e não JPA: são poucas
 * operações, todas "de uma linha só", e a mais importante (usar o token) é
 * um UPDATE ... RETURNING que a JPA não expressa bem.
 */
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

    /** Quantos tokens deste tipo o usuário pediu desde {@code since} — base do limite por hora. */
    public int countSince(UUID userId, AccountTokenPurpose purpose, Instant since) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM account_tokens WHERE user_id = ? AND purpose = ? AND created_at > ?",
                Integer.class, userId, purpose.name(), Timestamp.from(since));
        return count == null ? 0 : count;
    }

    /**
     * Um pedido novo INVALIDA os anteriores ainda abertos: só o link mais
     * recente funciona. Se a pessoa pediu três vezes, os dois primeiros
     * e-mails (que podem ter ido parar em lugar errado) deixam de valer.
     */
    public void invalidateOpen(UUID userId, AccountTokenPurpose purpose) {
        jdbc.update("UPDATE account_tokens SET used_at = clock_timestamp() "
                + "WHERE user_id = ? AND purpose = ? AND used_at IS NULL", userId, purpose.name());
    }

    /**
     * USA o token: marca como usado e devolve o dono, numa instrução só.
     *
     * Por que não "SELECT para conferir, depois UPDATE"? Entre as duas, um
     * segundo clique no mesmo link (ou um atacante) passaria pela conferência
     * também — o token seria usado duas vezes. Com o UPDATE condicional, o
     * próprio banco garante: a primeira instrução que chegar marca used_at; a
     * segunda não encontra mais "used_at IS NULL" e volta vazia. Isso é o que
     * se chama de operação ATÔMICA (indivisível).
     */
    public Optional<UUID> consume(String tokenHash, AccountTokenPurpose purpose) {
        return jdbc.query("""
                UPDATE account_tokens SET used_at = clock_timestamp()
                WHERE token_hash = ? AND purpose = ? AND used_at IS NULL AND expires_at > clock_timestamp()
                RETURNING user_id
                """, (rs, i) -> rs.getObject("user_id", UUID.class), tokenHash, purpose.name())
                .stream().findFirst();
    }
}
