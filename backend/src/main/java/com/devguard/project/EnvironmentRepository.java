package com.devguard.project;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Mesma regra do ProjectRepository: tudo filtrado por organizationId. */
public interface EnvironmentRepository extends JpaRepository<Environment, UUID> {

    /** Uma consulta só para os ambientes de TODOS os projetos da organização (evita N+1 na listagem). */
    List<Environment> findAllByOrganizationIdOrderByCreatedAtAsc(UUID organizationId);

    List<Environment> findAllByOrganizationIdAndProjectIdOrderByCreatedAtAsc(UUID organizationId, UUID projectId);

    Optional<Environment> findByIdAndOrganizationIdAndProjectId(UUID id, UUID organizationId, UUID projectId);

    boolean existsByProjectIdAndSlug(UUID projectId, String slug);
}
