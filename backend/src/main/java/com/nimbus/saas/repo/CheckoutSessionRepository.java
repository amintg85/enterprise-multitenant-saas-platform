package com.nimbus.saas.repo;

import com.nimbus.saas.domain.CheckoutSession;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CheckoutSessionRepository extends JpaRepository<CheckoutSession, String> {
    java.util.Optional<CheckoutSession> findFirstByOrganizationIdAndStatusOrderByCreatedAtDesc(
            java.util.UUID organizationId, com.nimbus.saas.domain.Enums.CheckoutStatus status);
}
