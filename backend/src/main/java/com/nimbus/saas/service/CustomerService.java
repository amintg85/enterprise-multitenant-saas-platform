package com.nimbus.saas.service;

import com.nimbus.saas.domain.Customer;
import com.nimbus.saas.domain.CustomerSubscription;
import com.nimbus.saas.domain.Enums.CustomerStatus;
import com.nimbus.saas.domain.Enums.InvoiceStatus;
import com.nimbus.saas.domain.Enums.SubscriptionStatus;
import com.nimbus.saas.domain.Invoice;
import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.Plan;
import com.nimbus.saas.repo.CustomerRepository;
import com.nimbus.saas.repo.CustomerSubscriptionRepository;
import com.nimbus.saas.repo.InvoiceRepository;
import com.nimbus.saas.repo.OrganizationRepository;
import com.nimbus.saas.repo.PlanRepository;
import com.nimbus.saas.tenancy.TenantContext;
import com.nimbus.saas.web.dto.CustomerDtos.CustomerDetail;
import com.nimbus.saas.web.dto.CustomerDtos.CustomerRequest;
import com.nimbus.saas.web.dto.CustomerDtos.CustomerView;
import com.nimbus.saas.web.dto.CustomerDtos.InvoiceView;
import com.nimbus.saas.web.dto.CustomerDtos.SubscriptionRequest;
import com.nimbus.saas.web.dto.CustomerDtos.SubscriptionView;
import com.nimbus.saas.web.dto.PageResponse;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The tenant's own customers and the subscriptions they hold (the data behind MRR analytics). */
@Service
public class CustomerService {
    static final Set<String> CUSTOMER_SORTS = Set.of("name", "email", "company", "country", "status", "createdAt", "mrrCents");
    static final Set<String> SUBSCRIPTION_SORTS = Set.of("planName", "mrrCents", "status", "startedAt");
    private static final EnumSet<SubscriptionStatus> LIVE = EnumSet.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.TRIALING);

    private final CustomerRepository customers;
    private final CustomerSubscriptionRepository subscriptions;
    private final InvoiceRepository invoices;
    private final OrganizationRepository organizations;
    private final PlanRepository plans;
    private final AuditService audit;
    private final CacheVersions cache;
    private final Clock clock;

    public CustomerService(CustomerRepository customers, CustomerSubscriptionRepository subscriptions, InvoiceRepository invoices,
            OrganizationRepository organizations, PlanRepository plans, AuditService audit, CacheVersions cache, Clock clock) {
        this.customers = customers;
        this.subscriptions = subscriptions;
        this.invoices = invoices;
        this.organizations = organizations;
        this.plans = plans;
        this.audit = audit;
        this.cache = cache;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ customers

    @Transactional(readOnly = true)
    public PageResponse<CustomerView> search(String q, String status, String country, int page, int size, String sort) {
        UUID orgId = TenantContext.require();
        CustomerStatus statusFilter = Params.parseOptional(CustomerStatus.class, status, "status");
        Specification<Customer> spec = (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            where.add(cb.equal(root.get("organizationId"), orgId));
            if (q != null && !q.isBlank()) {
                String like = Params.likePattern(q);
                where.add(cb.or(cb.like(cb.lower(root.get("name")), like, '\\'), cb.like(cb.lower(root.get("email")), like, '\\'),
                        cb.like(cb.lower(cb.coalesce(root.get("company"), "")), like, '\\')));
            }
            if (statusFilter != null) where.add(cb.equal(root.get("status"), statusFilter));
            if (country != null && !country.isBlank()) where.add(cb.equal(root.get("country"), country.trim().toUpperCase(Locale.ROOT)));
            return cb.and(where.toArray(Predicate[]::new));
        };
        Page<Customer> result = customers.findAll(spec,
                Params.page(page, size, sort, CUSTOMER_SORTS, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id"))));
        return PageResponse.of(result, CustomerService::toView);
    }

    @Transactional(readOnly = true)
    public CustomerDetail detail(UUID id) {
        UUID orgId = TenantContext.require();
        Customer customer = Scoped.require(customers.findById(id), "Customer");
        List<SubscriptionView> subs = subscriptions.findByOrganizationIdAndCustomerIdOrderByStartedAtDesc(orgId, id).stream()
                .map(s -> toView(s, customer.getName())).toList();
        Instant now = clock.instant();
        List<InvoiceView> recent = invoices.findTop24ByOrganizationIdAndCustomerIdOrderByIssuedAtDesc(orgId, id).stream()
                .map(i -> InvoiceService.toView(i, customer.getName(), now)).toList();
        return new CustomerDetail(toView(customer), subs, recent, invoices.sumByCustomerAndStatus(orgId, id, InvoiceStatus.PAID),
                invoices.sumByCustomerAndStatus(orgId, id, InvoiceStatus.OPEN));
    }

    @Transactional
    public CustomerView create(CustomerRequest request) {
        UUID orgId = TenantContext.require();
        Organization org = organizations.findForUpdate(orgId).orElseThrow();
        Entitlements.requireWritable(org, clock);
        Plan plan = plans.findById(org.getPlanId()).orElseThrow();
        if (customers.countByOrganizationId(orgId) >= plan.getCustomerLimit()) {
            throw ApiException.planLimit("The " + plan.getName() + " plan includes up to " + plan.getCustomerLimit()
                    + " customers. Upgrade to add more.");
        }
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (customers.existsByOrganizationIdAndEmail(orgId, email)) {
            throw ApiException.conflict("A customer with this email already exists.");
        }
        Customer customer = new Customer();
        customer.setOrganizationId(orgId);
        apply(customer, request, email);
        customers.save(customer);
        audit.record("customer.created", "customer", customer.getId(), "Added customer " + customer.getName(), Map.of());
        cache.bumpTenant(orgId);
        return toView(customer);
    }

    @Transactional
    public CustomerView update(UUID id, CustomerRequest request) {
        UUID orgId = TenantContext.require();
        Customer customer = Scoped.require(customers.findById(id), "Customer");
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (customers.existsByOrganizationIdAndEmailAndIdNot(orgId, email, id)) {
            throw ApiException.conflict("Another customer already uses this email.");
        }
        apply(customer, request, email);
        audit.record("customer.updated", "customer", customer.getId(), "Updated customer " + customer.getName(), Map.of());
        cache.bumpTenant(orgId);
        return toView(customer);
    }

    @Transactional
    public void delete(UUID id) {
        Customer customer = Scoped.require(customers.findById(id), "Customer");
        customers.delete(customer);
        audit.record("customer.deleted", "customer", id, "Deleted customer " + customer.getName() + " and their subscriptions and invoices",
                Map.of("email", customer.getEmail()));
        cache.bumpTenant(customer.getOrganizationId());
    }

    private static void apply(Customer customer, CustomerRequest request, String email) {
        customer.setName(request.name().trim());
        customer.setEmail(email);
        customer.setCompany(blankToNull(request.company()));
        customer.setCountry(blankToNull(request.country()));
        customer.setStatus(Params.parse(CustomerStatus.class, request.status(), "status"));
        customer.setNotes(blankToNull(request.notes()));
    }

    // ------------------------------------------------------------------ subscriptions

    @Transactional(readOnly = true)
    public PageResponse<SubscriptionView> subscriptions(String q, String status, int page, int size, String sort) {
        UUID orgId = TenantContext.require();
        SubscriptionStatus statusFilter = Params.parseOptional(SubscriptionStatus.class, status, "status");
        Specification<CustomerSubscription> spec = (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            where.add(cb.equal(root.get("organizationId"), orgId));
            if (statusFilter != null) where.add(cb.equal(root.get("status"), statusFilter));
            if (q != null && !q.isBlank()) {
                var customer = query.subquery(UUID.class);
                var c = customer.from(Customer.class);
                String like = Params.likePattern(q);
                customer.select(c.get("id")).where(cb.equal(c.get("organizationId"), orgId),
                        cb.or(cb.like(cb.lower(c.get("name")), like, '\\'), cb.like(cb.lower(c.get("email")), like, '\\')));
                where.add(cb.or(cb.like(cb.lower(root.get("planName")), like, '\\'), root.get("customerId").in(customer)));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
        Page<CustomerSubscription> result = subscriptions.findAll(spec,
                Params.page(page, size, sort, SUBSCRIPTION_SORTS, Sort.by(Sort.Direction.DESC, "startedAt").and(Sort.by("id"))));
        Map<UUID, String> names = customerNames(orgId, result.getContent().stream().map(CustomerSubscription::getCustomerId).toList());
        return PageResponse.of(result, s -> toView(s, names.getOrDefault(s.getCustomerId(), "")));
    }

    @Transactional
    public SubscriptionView createSubscription(SubscriptionRequest request) {
        UUID orgId = TenantContext.require();
        Entitlements.requireWritable(organizations.findForUpdate(orgId).orElseThrow(), clock);
        Customer customer = Scoped.require(customers.findById(request.customerId()), "Customer");
        SubscriptionStatus status = Params.parse(SubscriptionStatus.class, request.status(), "status");
        if (status == SubscriptionStatus.CANCELED) {
            throw ApiException.badRequest("A new subscription can't start out canceled.");
        }
        Instant started = request.startedOn() == null ? clock.instant() : request.startedOn().atStartOfDay().toInstant(ZoneOffset.UTC);
        if (started.isAfter(clock.instant())) {
            throw ApiException.badRequest("Start date can't be in the future.");
        }
        CustomerSubscription sub = new CustomerSubscription();
        sub.setOrganizationId(orgId);
        sub.setCustomerId(customer.getId());
        sub.setPlanName(request.planName().trim());
        sub.setMrrCents(request.mrrCents());
        sub.setStatus(status);
        sub.setStartedAt(started);
        subscriptions.save(sub);
        CustomerStatus derived = status == SubscriptionStatus.TRIALING ? CustomerStatus.TRIAL : CustomerStatus.ACTIVE;
        if (customer.getStatus() != CustomerStatus.ACTIVE) {
            customer.setStatus(derived);
        }
        audit.record("subscription.created", "subscription", sub.getId(),
                "Started " + sub.getPlanName() + " for " + customer.getName() + " at " + money(sub.getMrrCents()) + "/mo",
                Map.of("mrrCents", sub.getMrrCents()));
        cache.bumpTenant(orgId);
        return toView(sub, customer.getName());
    }

    /** Status transitions; cancelling the last live subscription marks the customer as churned. */
    @Transactional
    public SubscriptionView changeSubscriptionStatus(UUID id, String rawStatus) {
        UUID orgId = TenantContext.require();
        CustomerSubscription sub = Scoped.require(subscriptions.findById(id), "Subscription");
        SubscriptionStatus next = Params.parse(SubscriptionStatus.class, rawStatus, "status");
        if (sub.getStatus() == SubscriptionStatus.CANCELED) {
            throw ApiException.conflict("Canceled subscriptions can't be reactivated. Create a new subscription instead.");
        }
        SubscriptionStatus previous = sub.getStatus();
        sub.setStatus(next);
        Customer customer = Scoped.require(customers.findById(sub.getCustomerId()), "Customer");
        if (next == SubscriptionStatus.CANCELED) {
            sub.setCanceledAt(clock.instant());
            subscriptions.flush();
            if (!subscriptions.existsByOrganizationIdAndCustomerIdAndStatusIn(orgId, customer.getId(), LIVE)) {
                customer.setStatus(CustomerStatus.CHURNED);
            }
        } else if (next == SubscriptionStatus.ACTIVE && customer.getStatus() != CustomerStatus.ACTIVE) {
            customer.setStatus(CustomerStatus.ACTIVE);
        }
        audit.record("subscription.status_changed", "subscription", sub.getId(),
                customer.getName() + ": " + sub.getPlanName() + " " + previous + " → " + next, Map.of("from", previous.name(), "to", next.name()));
        cache.bumpTenant(orgId);
        return toView(sub, customer.getName());
    }

    Map<UUID, String> customerNames(UUID orgId, List<UUID> ids) {
        if (ids.isEmpty()) return new HashMap<>();
        return customers.findByOrganizationIdAndIdIn(orgId, Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(Customer::getId, Customer::getName, (a, b) -> a));
    }

    // ------------------------------------------------------------------ mapping

    static CustomerView toView(Customer c) {
        return new CustomerView(c.getId(), c.getName(), c.getEmail(), c.getCompany(), c.getCountry(), c.getStatus().name(), c.getNotes(),
                c.getMrrCents(), c.getCreatedAt(), c.getUpdatedAt());
    }

    static SubscriptionView toView(CustomerSubscription s, String customerName) {
        return new SubscriptionView(s.getId(), s.getCustomerId(), customerName, s.getPlanName(), s.getMrrCents(), s.getStatus().name(),
                s.getStartedAt(), s.getCanceledAt());
    }

    static String money(long cents) {
        return String.format(Locale.US, "$%,.2f", cents / 100.0);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
