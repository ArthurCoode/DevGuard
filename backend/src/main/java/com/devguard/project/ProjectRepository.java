package com.devguard.project;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Todo método recebe organizationId; nenhum serviço usa findById(id). Com o filtro na própria consulta,
 * um id de projeto de outra organização simplesmente não existe aqui (IDOR).
 */
public interface ProjectRepository extends JpaRepository<Project, UUID> {

    List<Project> findAllByOrganizationIdOrderByNameAsc(UUID organizationId);

    Optional<Project> findByIdAndOrganizationId(UUID id, UUID organizationId);

    boolean existsByOrganizationIdAndSlug(UUID organizationId, String slug);
}
