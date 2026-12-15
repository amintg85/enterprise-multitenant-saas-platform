package com.nimbus.saas.repo;

import com.nimbus.saas.domain.Invoice;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID>, JpaSpecificationExecutor<Invoice> {
    List<Invoice> findTop24ByOrganizationIdAndCustomerIdOrderByIssuedAtDesc(UUID organizationId, UUID customerId);

    @Query(value = "select coalesce(max(cast(substring(number from 5) as integer)), 1000) from invoices "
            + "where organization_id = :org and number ~ '^INV-[0-9]+$'", nativeQuery = true)
    int maxNumber(UUID org);

    @Query("select coalesce(sum(i.amountCents), 0) from Invoice i where i.organizationId = :org and i.customerId = :customer and i.status = :status")
    long sumByCustomerAndStatus(UUID org, UUID customer, com.nimbus.saas.domain.Enums.InvoiceStatus status);
}
