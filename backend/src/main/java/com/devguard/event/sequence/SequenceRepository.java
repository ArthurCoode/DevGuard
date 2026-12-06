package com.devguard.event.sequence;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SequenceRepository extends JpaRepository<Sequence, UUID> {

    /**
     * @EntityGraph("steps") busca as etapas na MESMA consulta (um LEFT JOIN).
     * É a forma declarativa do "join fetch": sem ele, listar 10 sequências e
     * acessar as etapas de cada uma faria 1 + 10 consultas (N+1).
     */
    @EntityGraph(attributePaths = "steps")
    List<Sequence> findAllByOrganizationIdAndProjectIdOrderByNameAsc(UUID organizationId, UUID projectId);

    @EntityGraph(attributePaths = "steps")
    Optional<Sequence> findByIdAndOrganizationIdAndProjectId(UUID id, UUID organizationId, UUID projectId);

    boolean existsByProjectIdAndName(UUID projectId, String name);

    boolean existsByProjectIdAndTriggerEvent(UUID projectId, String triggerEvent);
}
