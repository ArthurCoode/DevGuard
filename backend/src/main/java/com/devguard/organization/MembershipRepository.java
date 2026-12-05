package com.devguard.organization;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {

    /**
     * "join fetch" traz a organização na MESMA consulta. Sem ele, para cada
     * membership o Hibernate faria um SELECT extra para buscar a organização
     * (o famoso problema N+1).
     */
    @Query("""
            select m from Membership m
            join fetch m.organization
            where m.user.id = :userId
            order by m.organization.name
            """)
    List<Membership> findAllByUserIdWithOrganization(@Param("userId") UUID userId);

    /** Usada em TODA operação dentro de uma organização: existe índice único (organization_id, user_id). */
    @Query("""
            select m from Membership m
            where m.organization.id = :organizationId
              and m.user.id = :userId
            """)
    Optional<Membership> findByOrganizationAndUser(@Param("organizationId") UUID organizationId,
                                                   @Param("userId") UUID userId);
}
