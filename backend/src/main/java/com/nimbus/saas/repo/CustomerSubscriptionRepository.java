package com.nimbus.saas.repo;

import com.nimbus.saas.domain.CustomerSubscription;
import java.util.List;
import java.util.Collection;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface CustomerSubscriptionRepository
        extends JpaRepository<CustomerSubscription, UUID>, JpaSpecificationExecutor<CustomerSubscription> {
    List<CustomerSubscription> findByOrganizationIdAndCustomerIdOrderByStartedAtDesc(UUID organizationId, UUID customerId);

    boolean existsByOrganizationIdAndCustomerIdAndStatusIn(UUID organizationId, UUID customerId,
            Collection<com.nimbus.saas.domain.Enums.SubscriptionStatus> statuses);
}
