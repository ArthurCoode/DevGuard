package com.devguard.project;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EnvironmentRepository extends JpaRepository<Environment, UUID> {

    /** Uma consulta para os ambientes de todos os projetos (evita N+1). */
    List<Environment> findAllByOrganizationIdOrderByCreatedAtAsc(UUID organizationId);

    List<Environment> findAllByOrganizationIdAndProjectIdOrderByCreatedAtAsc(UUID organizationId, UUID projectId);

    Optional<Environment> findByIdAndOrganizationIdAndProjectId(UUID id, UUID organizationId, UUID projectId);

    boolean existsByProjectIdAndSlug(UUID projectId, String slug);
}
