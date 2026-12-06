package com.devguard.alert;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AlertRuleRepository extends JpaRepository<AlertRule, UUID> {

    List<AlertRule> findAllByOrganizationIdAndProjectIdOrderByNameAsc(UUID organizationId, UUID projectId);

    Optional<AlertRule> findByIdAndOrganizationIdAndProjectId(UUID id, UUID organizationId, UUID projectId);

    boolean existsByProjectIdAndName(UUID projectId, String name);
}
