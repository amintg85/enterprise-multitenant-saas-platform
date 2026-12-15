package com.nimbus.saas.repo;

import com.nimbus.saas.domain.BillingInvoice;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillingInvoiceRepository extends JpaRepository<BillingInvoice, UUID> {
    List<BillingInvoice> findTop24ByOrganizationIdOrderByIssuedAtDesc(UUID organizationId);

    Optional<BillingInvoice> findByStripeInvoiceId(String stripeInvoiceId);
}
