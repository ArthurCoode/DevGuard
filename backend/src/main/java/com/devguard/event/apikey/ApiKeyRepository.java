package com.devguard.event.apikey;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiKeyRepository extends JpaRepository<ApiKey, UUID> {

    /** Usada na autenticação de CADA evento recebido: key_hash tem índice único. */
    Optional<ApiKey> findByKeyHash(String keyHash);

    List<ApiKey> findAllByOrganizationIdAndProjectIdOrderByCreatedAtDesc(UUID organizationId, UUID projectId);

    Optional<ApiKey> findByIdAndOrganizationIdAndProjectId(UUID id, UUID organizationId, UUID projectId);
}
