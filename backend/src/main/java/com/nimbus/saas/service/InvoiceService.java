package com.nimbus.saas.service;

import com.nimbus.saas.domain.Customer;
import com.nimbus.saas.domain.CustomerSubscription;
import com.nimbus.saas.domain.Enums.InvoiceStatus;
import com.nimbus.saas.domain.Invoice;
import com.nimbus.saas.repo.CustomerRepository;
import com.nimbus.saas.repo.CustomerSubscriptionRepository;
import com.nimbus.saas.repo.InvoiceRepository;
import com.nimbus.saas.repo.OrganizationRepository;
import com.nimbus.saas.tenancy.TenantContext;
import com.nimbus.saas.web.dto.CustomerDtos.InvoiceRequest;
import com.nimbus.saas.web.dto.CustomerDtos.InvoiceView;
import com.nimbus.saas.web.dto.PageResponse;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Invoices the tenant issues to its customers. Numbers are sequential per organization (INV-1001, INV-1002, ...). */
@Service
public class InvoiceService {
    static final Set<String> SORTS = Set.of("number", "amountCents", "status", "issuedAt", "dueAt", "paidAt");

    private final InvoiceRepository invoices;
    private final CustomerRepository customers;
    private final CustomerSubscriptionRepository subscriptions;
    private final OrganizationRepository organizations;
    private final CustomerService customerService;
    private final AuditService audit;
    private final CacheVersions cache;
    private final Clock clock;

    public InvoiceService(InvoiceRepository invoices, CustomerRepository customers, CustomerSubscriptionRepository subscriptions,
            OrganizationRepository organizations, CustomerService customerService, AuditService audit, CacheVersions cache, Clock clock) {
        this.invoices = invoices;
        this.customers = customers;
        this.subscriptions = subscriptions;
        this.organizations = organizations;
        this.customerService = customerService;
        this.audit = audit;
        this.cache = cache;
        this.clock = clock;
    }

    /** @param status OPEN, PAID, VOID, UNCOLLECTIBLE, or the virtual status OVERDUE (open and past due). */
    @Transactional(readOnly = true)
    public PageResponse<InvoiceView> search(String q, String status, UUID customerId, int page, int size, String sort) {
        UUID orgId = TenantContext.require();
        Instant now = clock.instant();
        boolean overdue = "OVERDUE".equalsIgnoreCase(status == null ? "" : status.trim());
        InvoiceStatus statusFilter = overdue ? InvoiceStatus.OPEN : Params.parseOptional(InvoiceStatus.class, status, "status");
        Specification<Invoice> spec = (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            where.add(cb.equal(root.get("organizationId"), orgId));
            if (statusFilter != null) where.add(cb.equal(root.get("status"), statusFilter));
            if (overdue) where.add(cb.lessThan(root.get("dueAt"), now));
            if (customerId != null) where.add(cb.equal(root.get("customerId"), customerId));
            if (q != null && !q.isBlank()) {
                String like = Params.likePattern(q);
                var sub = query.subquery(UUID.class);
                var c = sub.from(Customer.class);
                sub.select(c.get("id")).where(cb.equal(c.get("organizationId"), orgId),
                        cb.or(cb.like(cb.lower(c.get("name")), like, '\\'), cb.like(cb.lower(c.get("email")), like, '\\')));
                where.add(cb.or(cb.like(cb.lower(root.get("number")), like, '\\'), root.get("customerId").in(sub)));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
        Page<Invoice> result = invoices.findAll(spec,
                Params.page(page, size, sort, SORTS, Sort.by(Sort.Direction.DESC, "issuedAt").and(Sort.by(Sort.Direction.DESC, "number"))));
        Map<UUID, String> names = customerService.customerNames(orgId, result.getContent().stream().map(Invoice::getCustomerId).toList());
        return PageResponse.of(result, i -> toView(i, names.getOrDefault(i.getCustomerId(), ""), now));
    }

    @Transactional
    public InvoiceView create(InvoiceRequest request) {
        UUID orgId = TenantContext.require();
        Customer customer = Scoped.require(customers.findById(request.customerId()), "Customer");
        if (request.subscriptionId() != null) {
            CustomerSubscription sub = Scoped.require(subscriptions.findById(request.subscriptionId()), "Subscription");
            if (!sub.getCustomerId().equals(customer.getId())) {
                throw ApiException.badRequest("That subscription belongs to a different customer.");
            }
        }
        if (request.dueOn().isBefore(request.issuedOn())) {
            throw ApiException.badRequest("The due date can't be before the issue date.");
        }
        // Lock the organization row so concurrent requests cannot allocate the same invoice number.
        organizations.findForUpdate(orgId).orElseThrow();
        Invoice invoice = new Invoice();
        invoice.setOrganizationId(orgId);
        invoice.setCustomerId(customer.getId());
        invoice.setSubscriptionId(request.subscriptionId());
        invoice.setNumber("INV-" + (invoices.maxNumber(orgId) + 1));
        invoice.setAmountCents(request.amountCents());
        invoice.setStatus(InvoiceStatus.OPEN);
        invoice.setIssuedAt(request.issuedOn().atStartOfDay().toInstant(ZoneOffset.UTC));
        invoice.setDueAt(request.dueOn().atStartOfDay().toInstant(ZoneOffset.UTC));
        invoices.save(invoice);
        audit.record("invoice.created", "invoice", invoice.getId(),
                "Issued " + invoice.getNumber() + " to " + customer.getName() + " for " + CustomerService.money(invoice.getAmountCents()),
                Map.of("amountCents", invoice.getAmountCents()));
        cache.bumpTenant(orgId);
        return toView(invoice, customer.getName(), clock.instant());
    }

    @Transactional
    public InvoiceView markPaid(UUID id) {
        Invoice invoice = Scoped.require(invoices.findById(id), "Invoice");
        if (invoice.getStatus() != InvoiceStatus.OPEN) {
            throw ApiException.conflict("Only open invoices can be marked as paid (this one is " + invoice.getStatus() + ").");
        }
        invoice.setStatus(InvoiceStatus.PAID);
        invoice.setPaidAt(clock.instant());
        return finish(invoice, "invoice.paid", "Marked " + invoice.getNumber() + " as paid");
    }

    @Transactional
    public InvoiceView markVoid(UUID id) {
        Invoice invoice = Scoped.require(invoices.findById(id), "Invoice");
        if (invoice.getStatus() != InvoiceStatus.OPEN) {
            throw ApiException.conflict("Only open invoices can be voided (this one is " + invoice.getStatus() + ").");
        }
        invoice.setStatus(InvoiceStatus.VOID);
        return finish(invoice, "invoice.voided", "Voided " + invoice.getNumber());
    }

    private InvoiceView finish(Invoice invoice, String action, String summary) {
        String customerName = customers.findById(invoice.getCustomerId()).map(Customer::getName).orElse("");
        audit.record(action, "invoice", invoice.getId(), summary + " (" + customerName + ", " + CustomerService.money(invoice.getAmountCents()) + ")",
                Map.of("amountCents", invoice.getAmountCents()));
        cache.bumpTenant(invoice.getOrganizationId());
        return toView(invoice, customerName, clock.instant());
    }

    static InvoiceView toView(Invoice i, String customerName, Instant now) {
        return new InvoiceView(i.getId(), i.getNumber(), i.getCustomerId(), customerName, i.getSubscriptionId(), i.getAmountCents(),
                i.getCurrency(), i.getStatus().name(), i.isOverdue(now), i.getIssuedAt(), i.getDueAt(), i.getPaidAt());
    }
}
