package com.devguard.project;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * REGRA DO MÓDULO: todo método recebe organizationId.
 *
 * Repare que não usamos findById(id) em nenhum serviço de projeto. Se
 * usássemos, um usuário da Org A poderia passar o id de um projeto da Org B
 * na URL e, se algum serviço esquecesse de conferir, veria os dados dela.
 * Esse tipo de falha tem nome: IDOR (Insecure Direct Object Reference), e é
 * uma das vulnerabilidades mais comuns em SaaS multi-tenant.
 * Com o filtro na própria consulta, esquecer a conferência é impossível.
 */
public interface ProjectRepository extends JpaRepository<Project, UUID> {

    List<Project> findAllByOrganizationIdOrderByNameAsc(UUID organizationId);

    Optional<Project> findByIdAndOrganizationId(UUID id, UUID organizationId);

    boolean existsByOrganizationIdAndSlug(UUID organizationId, String slug);
}
