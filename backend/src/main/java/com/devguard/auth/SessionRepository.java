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

    /** SELECT ... FOR UPDATE: dois refresh simultâneos com o mesmo token são serializados, em vez de os dois rotacionarem. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Session> findByRefreshTokenHash(String refreshTokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Session> findByPreviousRefreshTokenHash(String previousRefreshTokenHash);

    Optional<Session> findByIdAndUserId(UUID id, UUID userId);

    List<Session> findAllByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastUsedAtDesc(UUID userId, Instant now);

    /** clearAutomatically: depois do UPDATE em massa, entidades Session já carregadas estariam desatualizadas. */
    @Modifying(clearAutomatically = true)
    @Query("update Session s set s.revokedAt = :now, s.revokedReason = :reason "
            + "where s.userId = :userId and s.revokedAt is null")
    int revokeAllActive(@Param("userId") UUID userId, @Param("reason") String reason, @Param("now") Instant now);

    boolean existsByIdAndRevokedAtIsNullAndExpiresAtAfter(UUID id, Instant now);
}
