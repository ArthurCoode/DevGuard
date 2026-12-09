package com.devguard.auth;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SessionRepository extends JpaRepository<Session, UUID> {

    /**
     * PESSIMISTIC_WRITE gera "SELECT ... FOR UPDATE": a linha fica travada até
     * o fim da transação. Se duas requisições de refresh chegarem ao mesmo
     * tempo com o mesmo token, a segunda espera a primeira terminar, em vez
     * de as duas rotacionarem o token em paralelo e uma "perder" a troca.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Session> findByRefreshTokenHash(String refreshTokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Session> findByPreviousRefreshTokenHash(String previousRefreshTokenHash);

    Optional<Session> findByIdAndUserId(UUID id, UUID userId);

    List<Session> findAllByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastUsedAtDesc(UUID userId, Instant now);

    /**
     * Encerra TODAS as sessões ativas de um usuário num único UPDATE (em vez de
     * carregar e salvar uma por uma). clearAutomatically: depois de um UPDATE
     * em massa, objetos Session já carregados nesta transação estariam
     * desatualizados; limpar o contexto evita usar dado velho.
     */
    @Modifying(clearAutomatically = true)
    @Query("update Session s set s.revokedAt = :now, s.revokedReason = :reason "
            + "where s.userId = :userId and s.revokedAt is null")
    int revokeAllActive(@Param("userId") UUID userId, @Param("reason") String reason, @Param("now") Instant now);

    /** Usado a cada requisição autenticada: consulta pela chave primária, muito barata. */
    boolean existsByIdAndRevokedAtIsNullAndExpiresAtAfter(UUID id, Instant now);
}
