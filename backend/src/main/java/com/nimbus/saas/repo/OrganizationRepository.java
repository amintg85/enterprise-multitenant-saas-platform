package com.nimbus.saas.repo;

import com.nimbus.saas.domain.Organization;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface OrganizationRepository extends JpaRepository<Organization, UUID>, JpaSpecificationExecutor<Organization> {
    boolean existsBySlug(String slug);

    /** Row lock that serializes per-organization sequences (e.g. invoice numbers). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Organization o where o.id = :id")
    Optional<Organization> findForUpdate(UUID id);

    Optional<Organization> findByStripeCustomerId(String stripeCustomerId);

    Optional<Organization> findByStripeSubscriptionId(String stripeSubscriptionId);
}
