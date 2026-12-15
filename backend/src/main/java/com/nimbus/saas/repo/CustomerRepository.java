package com.nimbus.saas.repo;

import com.nimbus.saas.domain.Customer;
import java.util.List;
import java.util.Collection;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface CustomerRepository extends JpaRepository<Customer, UUID>, JpaSpecificationExecutor<Customer> {
    boolean existsByOrganizationIdAndEmail(UUID organizationId, String email);

    boolean existsByOrganizationIdAndEmailAndIdNot(UUID organizationId, String email, UUID id);

    long countByOrganizationId(UUID organizationId);

    List<Customer> findByOrganizationIdAndIdIn(UUID organizationId, Collection<UUID> ids);
}
