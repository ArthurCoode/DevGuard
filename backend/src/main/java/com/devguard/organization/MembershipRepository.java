package com.devguard.organization;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {

    /** join fetch: traz a organização na mesma consulta (evita N+1). */
    @Query("""
            select m from Membership m
            join fetch m.organization
            where m.user.id = :userId
            order by m.organization.name
            """)
    List<Membership> findAllByUserIdWithOrganization(@Param("userId") UUID userId);

    @Query("""
            select m from Membership m
            where m.organization.id = :organizationId
              and m.user.id = :userId
            """)
    Optional<Membership> findByOrganizationAndUser(@Param("organizationId") UUID organizationId,
                                                   @Param("userId") UUID userId);

    @Query("""
            select m from Membership m
            join fetch m.user
            where m.organization.id = :organizationId
            order by m.user.name
            """)
    List<Membership> findAllByOrganizationWithUser(@Param("organizationId") UUID organizationId);

    @Query("""
            select count(m) from Membership m
            where m.organization.id = :organizationId and m.role = :role
            """)
    long countByOrganizationAndRole(@Param("organizationId") UUID organizationId, @Param("role") Role role);

    @Query("""
            select count(m) > 0 from Membership m
            where m.organization.id = :organizationId and m.user.email = :email
            """)
    boolean existsByOrganizationAndEmail(@Param("organizationId") UUID organizationId,
                                         @Param("email") String email);
}
