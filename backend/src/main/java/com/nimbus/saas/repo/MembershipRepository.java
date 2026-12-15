package com.nimbus.saas.repo;

import com.nimbus.saas.domain.Membership;
import com.nimbus.saas.domain.Role;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {
    Optional<Membership> findByOrganizationIdAndUserId(UUID organizationId, UUID userId);

    Optional<Membership> findByIdAndOrganizationId(UUID id, UUID organizationId);

    List<Membership> findByUserIdOrderByCreatedAt(UUID userId);

    List<Membership> findByOrganizationIdOrderByCreatedAt(UUID organizationId);

    List<Membership> findByOrganizationIdAndRoleIn(UUID organizationId, List<Role> roles);

    long countByOrganizationId(UUID organizationId);

    long countByOrganizationIdAndRole(UUID organizationId, Role role);
}
