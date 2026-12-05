package com.devguard.organization.invitation;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InvitationRepository extends JpaRepository<Invitation, UUID> {

    /** Travado: impede que o mesmo convite seja aceito duas vezes em paralelo. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Invitation> findByTokenHash(String tokenHash);

    Optional<Invitation> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /** Convites ainda não aceitos nem revogados (incluindo expirados) para um e-mail. */
    List<Invitation> findAllByOrganizationIdAndEmailAndAcceptedAtIsNullAndRevokedAtIsNull(
            UUID organizationId, String email);

    /** Convites em aberto e válidos, para a tela de administração. */
    List<Invitation> findAllByOrganizationIdAndAcceptedAtIsNullAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(
            UUID organizationId, Instant now);
}
