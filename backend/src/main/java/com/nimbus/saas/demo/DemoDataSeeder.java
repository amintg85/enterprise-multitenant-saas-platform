package com.nimbus.saas.demo;

import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.service.AuthService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Seeds fictional demo tenants (all flagged {@code demo = true}) when {@code app.demo.seed} is enabled. The data is
 * generated from a fixed random seed relative to the current date, so charts always cover the last 18 months.
 * Runs once: if the platform admin account exists, nothing happens. Uses plain JDBC batches, outside Hibernate's
 * tenant filter, in a single transaction.
 */
@Component
@Order(10)
public class DemoDataSeeder implements ApplicationRunner {
    public static final String DEMO_PASSWORD = "Nimbus-demo-2026!";
    public static final String SUPER_ADMIN_EMAIL = "superadmin@nimbus.dev";
    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    private static final Map<String, UUID> PLAN_IDS = Map.of(
            "STARTER", UUID.fromString("7d0f3c1e-1a51-4c7a-9a5e-3b6a1f000001"),
            "GROWTH", UUID.fromString("7d0f3c1e-1a51-4c7a-9a5e-3b6a1f000002"),
            "ENTERPRISE", UUID.fromString("7d0f3c1e-1a51-4c7a-9a5e-3b6a1f000003"));
    private static final Map<String, Integer> PLAN_PRICES = Map.of("STARTER", 4900, "GROWTH", 19900, "ENTERPRISE", 79900);

    private static final String[] FIRST = {"Ava", "Liam", "Noah", "Emma", "Olivia", "Mateo", "Sofia", "Lucas", "Isla", "Ethan", "Amara", "Kenji",
            "Zara", "Diego", "Leila", "Omar", "Hana", "Felix", "Nora", "Ravi", "Elena", "Tomas", "Ines", "Kofi", "Mila", "Arjun", "Clara",
            "Yusuf", "Freya", "Jonah", "Aisha", "Theo", "Lena", "Marcus", "Sana", "Hugo", "Ingrid", "Malik", "Rosa", "Wei"};
    private static final String[] LAST = {"Johnson", "Garcia", "Kim", "Nguyen", "Patel", "Müller", "Rossi", "Silva", "Cohen", "Okafor",
            "Andersson", "Tanaka", "Dubois", "Kowalski", "Haddad", "O'Brien", "Novak", "Fischer", "Mensah", "Larsen", "Costa", "Ivanova",
            "Moreau", "Schmidt", "Reyes", "Yamamoto", "Hughes", "Bakker", "Lindqvist", "Santos"};
    private static final String[] COMPANY_A = {"Bright", "North", "Blue", "Silver", "Green", "Clear", "Summit", "River", "Oak", "Harbor",
            "Pioneer", "Cedar", "Golden", "Maple", "Coastal", "Alpine", "Union", "Metro", "Prairie", "Lakeside"};
    private static final String[] COMPANY_B = {"Medical", "Family Clinic", "Health Partners", "Care Group", "Wellness", "Dental",
            "Pediatrics", "Physio", "Labs", "Hospital"};
    private static final String[] SCHOOL_B = {"Academy", "Learning Center", "Prep School", "Tutoring", "Language School", "STEM Lab",
            "Montessori", "College", "Music School", "High School"};
    private static final String[] COUNTRIES = {"US", "US", "US", "US", "GB", "GB", "CA", "CA", "DE", "AU", "NL", "FR", "IE", "SE", "SG", "NZ"};

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final PasswordEncoder passwords;
    private final AppProperties props;
    private final Clock clock;

    public DemoDataSeeder(JdbcTemplate jdbc, PlatformTransactionManager txManager, PasswordEncoder passwords, AppProperties props, Clock clock) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
        this.passwords = passwords;
        this.props = props;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!props.demo().seed()) return;
        Integer existing = jdbc.queryForObject("select count(*) from users where email = ?", Integer.class, SUPER_ADMIN_EMAIL);
        if (existing != null && existing > 0) {
            log.info("Demo data already present; skipping seed");
            return;
        }
        long started = System.currentTimeMillis();
        tx.executeWithoutResult(status -> seed());
        log.info("Seeded demo data in {} ms (password for all demo accounts: see README)", System.currentTimeMillis() - started);
    }

    // ------------------------------------------------------------------ model

    record TenantSpec(String name, String slug, String plan, String subStatus, String orgStatus, int ageMonths, int customers,
            String ownerEmail, String ownerName, String[][] catalogue, String[] companySuffixes, int dailyCalls) {}

    private final List<Object[]> users = new ArrayList<>();
    private final List<Object[]> orgs = new ArrayList<>();
    private final List<Object[]> members = new ArrayList<>();
    private final List<Object[]> customers = new ArrayList<>();
    private final List<Object[]> subs = new ArrayList<>();
    private final List<Object[]> invoices = new ArrayList<>();
    private final List<Object[]> billing = new ArrayList<>();
    private final List<Object[]> usage = new ArrayList<>();
    private final List<Object[]> audit = new ArrayList<>();
    private final List<Object[]> notifications = new ArrayList<>();
    private final List<Object[]> invitations = new ArrayList<>();

    void seed() {
        Random rnd = new Random(42);
        Instant now = clock.instant();
        String hash = passwords.encode(DEMO_PASSWORD);

        UUID superAdmin = user(SUPER_ADMIN_EMAIL, "Avery Stone", hash, "SUPER_ADMIN", now.minus(Duration.ofDays(560)), now.minus(Duration.ofHours(3)));

        String[][] clinicPlans = {{"Clinic Basic", "14900"}, {"Clinic Pro", "39900"}, {"Multi-site", "89900"}, {"Hospital Suite", "189900"}};
        String[][] schoolPlans = {{"Classroom", "5900"}, {"School", "24900"}, {"District", "89900"}};
        String[][] genericPlans = {{"Basic", "2900"}, {"Team", "9900"}, {"Business", "29900"}};

        List<TenantSpec> specs = List.of(
                new TenantSpec("Lumen Health", "lumen-health", "GROWTH", "ACTIVE", "ACTIVE", 18, 140, "owner@lumen.example", "Maya Chen",
                        clinicPlans, COMPANY_B, 2600),
                new TenantSpec("Brightpath Learning", "brightpath-learning", "STARTER", "ACTIVE", "ACTIVE", 11, 80, "owner@brightpath.example",
                        "Daniel Okafor", schoolPlans, SCHOOL_B, 900),
                new TenantSpec("Northwind Analytics", "northwind-analytics", "ENTERPRISE", "ACTIVE", "ACTIVE", 16, 60, "owner@northwind.example",
                        "Grace Liu", genericPlans, COMPANY_B, 5200),
                new TenantSpec("Atlas Robotics", "atlas-robotics", "GROWTH", "ACTIVE", "ACTIVE", 13, 45, "owner@atlas.example", "Victor Hale",
                        genericPlans, COMPANY_B, 1800),
                new TenantSpec("Harbor Legal", "harbor-legal", "GROWTH", "PAST_DUE", "ACTIVE", 9, 30, "owner@harbor.example", "Nadia Farouk",
                        genericPlans, COMPANY_B, 700),
                new TenantSpec("Quill Publishing", "quill-publishing", "STARTER", "ACTIVE", "ACTIVE", 7, 25, "owner@quill.example", "Owen Price",
                        genericPlans, COMPANY_B, 400),
                new TenantSpec("Orbit Fitness", "orbit-fitness", "STARTER", "TRIALING", "ACTIVE", 0, 12, "owner@orbit.example", "Leah Moss",
                        genericPlans, COMPANY_B, 250),
                new TenantSpec("Summit Dental Group", "summit-dental", "ENTERPRISE", "ACTIVE", "ACTIVE", 14, 55, "owner@summit.example",
                        "Hiro Sato", clinicPlans, COMPANY_B, 3100),
                new TenantSpec("Kite Logistics", "kite-logistics", "GROWTH", "CANCELED", "ACTIVE", 12, 20, "owner@kite.example", "Ben Archer",
                        genericPlans, COMPANY_B, 120),
                new TenantSpec("Fjord Coffee Co.", "fjord-coffee", "STARTER", "TRIALING", "ACTIVE", 0, 8, "owner@fjord.example", "Astrid Berg",
                        genericPlans, COMPANY_B, 180),
                new TenantSpec("Pixel Forge Studio", "pixel-forge", "GROWTH", "ACTIVE", "SUSPENDED", 6, 18, "owner@pixelforge.example",
                        "Carmen Ruiz", genericPlans, COMPANY_B, 0));

        for (TenantSpec spec : specs) {
            seedTenant(spec, rnd, now, hash);
        }

        // Lumen Health gets a full team (one user per role), a pending invitation and some inbox items.
        UUID lumen = orgIdBySlug("lumen-health");
        UUID lumenOwner = userIdByEmail("owner@lumen.example");
        Instant lumenCreated = now.minus(Duration.ofDays(18 * 30L));
        UUID admin = user("admin@lumen.example", "Jordan Blake", hash, "USER", lumenCreated.plus(Duration.ofDays(3)), now.minus(Duration.ofDays(1)));
        UUID member = user("member@lumen.example", "Priya Natarajan", hash, "USER", lumenCreated.plus(Duration.ofDays(40)), now.minus(Duration.ofDays(2)));
        UUID viewer = user("viewer@lumen.example", "Sam Rivera", hash, "USER", lumenCreated.plus(Duration.ofDays(200)), now.minus(Duration.ofDays(6)));
        members.add(new Object[] {UUID.randomUUID(), lumen, admin, "ADMIN", ts(lumenCreated.plus(Duration.ofDays(3)))});
        members.add(new Object[] {UUID.randomUUID(), lumen, member, "MEMBER", ts(lumenCreated.plus(Duration.ofDays(40)))});
        members.add(new Object[] {UUID.randomUUID(), lumen, viewer, "VIEWER", ts(lumenCreated.plus(Duration.ofDays(200)))});
        // The Lumen owner also belongs to Brightpath as a viewer, to demonstrate switching organizations.
        members.add(new Object[] {UUID.randomUUID(), orgIdBySlug("brightpath-learning"), lumenOwner, "VIEWER", ts(now.minus(Duration.ofDays(90)))});
        invitations.add(new Object[] {UUID.randomUUID(), lumen, "analyst@lumen.example", "MEMBER", AuthService.sha256(AuthService.randomToken()),
                admin, ts(now.plus(Duration.ofDays(5))), ts(now.minus(Duration.ofDays(2)))});
        auditRow(lumen, admin, "admin@lumen.example", "member.role_changed", "membership", null,
                "Changed viewer@lumen.example from MEMBER to VIEWER", now.minus(Duration.ofDays(20)));
        auditRow(lumen, admin, "admin@lumen.example", "invitation.created", "invitation", null, "Invited analyst@lumen.example as MEMBER",
                now.minus(Duration.ofDays(2)));
        for (UUID u : List.of(lumenOwner, admin)) {
            notification(lumen, u, "billing.invoice_paid", "Payment received", "Your Nimbus Growth invoice was paid. Thank you!", "/billing",
                    now.minus(Duration.ofDays(12)), true);
            notification(lumen, u, "invoices.overdue", "Overdue invoices", "Some customer invoices are past due. Review them on the Invoices page.",
                    "/invoices?status=OVERDUE", now.minus(Duration.ofHours(30)), false);
        }
        notification(lumen, lumenOwner, "member.joined", "New team member", "Sam Rivera joined as VIEWER.", "/team", now.minus(Duration.ofDays(20)), true);
        auditRow(null, superAdmin, SUPER_ADMIN_EMAIL, "platform.tenant_suspended", "organization", orgIdBySlug("pixel-forge"),
                "Suspended Pixel Forge Studio (platform admin): Chargeback under review", now.minus(Duration.ofDays(4)));

        write();
    }

    private void seedTenant(TenantSpec spec, Random rnd, Instant now, String hash) {
        UUID orgId = UUID.randomUUID();
        Instant created = spec.ageMonths() == 0 ? now.minus(Duration.ofDays(3 + rnd.nextInt(6)))
                : ZonedDateTime.ofInstant(now, ZoneOffset.UTC).minusMonths(spec.ageMonths()).minusDays(rnd.nextInt(20)).toInstant();
        boolean paid = !spec.subStatus().equals("TRIALING");
        boolean canceled = spec.subStatus().equals("CANCELED");
        Instant periodEnd = paid && !canceled ? nextAnniversary(created, now) : null;
        String shortId = orgId.toString().substring(0, 8);
        orgs.add(new Object[] {orgId, spec.name(), spec.slug(), spec.orgStatus(), PLAN_IDS.get(canceled ? "STARTER" : spec.plan()),
                spec.subStatus(), paid ? null : ts(created.plus(Duration.ofDays(14))), periodEnd == null ? null : ts(periodEnd),
                spec.ownerEmail(), paid ? "cus_demo_" + shortId : null, paid && !canceled ? "sub_demo_" + shortId : null, ts(created)});
        UUID owner = user(spec.ownerEmail(), spec.ownerName(), hash, "USER", created, now.minus(Duration.ofHours(2 + rnd.nextInt(200))));
        members.add(new Object[] {UUID.randomUUID(), orgId, owner, "OWNER", ts(created)});
        auditRow(orgId, owner, spec.ownerEmail(), "organization.created", "organization", orgId,
                "Created organization " + spec.name() + " (14-day Starter trial)", created);

        // Nimbus -> tenant billing history: monthly invoices for the paid plan since the trial ended.
        if (paid) {
            ZonedDateTime start = ZonedDateTime.ofInstant(created.plus(Duration.ofDays(14)), ZoneOffset.UTC);
            Instant stop = canceled ? now.minus(Duration.ofDays(35)) : now;
            int n = 1;
            for (ZonedDateTime p = start; p.toInstant().isBefore(stop); p = p.plusMonths(1), n++) {
                boolean last = !p.plusMonths(1).toInstant().isBefore(now);
                boolean failed = last && spec.subStatus().equals("PAST_DUE");
                billing.add(new Object[] {UUID.randomUUID(), orgId, "NIM-" + spec.slug().substring(0, 3).toUpperCase() + "-" + String.format("%04d", n),
                        "Nimbus " + capitalize(spec.plan()) + " (monthly)", PLAN_PRICES.get(spec.plan()), failed ? "OPEN" : "PAID",
                        ts(p.toInstant()), ts(p.plusMonths(1).toInstant()), ts(p.toInstant()), failed ? null : ts(p.toInstant().plus(Duration.ofMinutes(4)))});
            }
            auditRow(orgId, null, "stripe", "billing.subscription_started", "organization", orgId, "Subscribed to " + capitalize(spec.plan()),
                    start.toInstant());
        }

        // API usage for the last 60 days (weekday-heavy).
        if (spec.dailyCalls() > 0) {
            LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
            for (int d = 59; d >= 0; d--) {
                LocalDate day = today.minusDays(d);
                if (day.atStartOfDay().toInstant(ZoneOffset.UTC).isBefore(created)) continue;
                boolean weekend = day.getDayOfWeek().getValue() >= 6;
                long calls = Math.round(spec.dailyCalls() * (weekend ? 0.35 : 1.0) * (0.75 + rnd.nextDouble() * 0.5) * (1 + (59 - d) * 0.004));
                usage.add(new Object[] {orgId, "api_calls", day, calls});
            }
        }

        // The tenant's own customers, subscriptions and invoices.
        List<Object[]> tenantInvoices = new ArrayList<>();
        long spanDays = Math.max(1, Duration.between(created, now).toDays());
        for (int i = 0; i < spec.customers(); i++) {
            UUID customerId = UUID.randomUUID();
            String first = FIRST[rnd.nextInt(FIRST.length)];
            String last = LAST[rnd.nextInt(LAST.length)];
            String company = COMPANY_A[rnd.nextInt(COMPANY_A.length)] + " " + spec.companySuffixes()[rnd.nextInt(spec.companySuffixes().length)];
            String email = (first + "." + last).toLowerCase().replaceAll("[^a-z.]", "") + i + "@" + company.toLowerCase().replaceAll("[^a-z]", "") + ".example";
            // Skew sign-ups toward recent months so growth is visible.
            double f = Math.sqrt(rnd.nextDouble());
            Instant customerCreated = created.plus(Duration.ofDays((long) (spanDays * f))).plus(Duration.ofMinutes(rnd.nextInt(1440)));
            if (customerCreated.isAfter(now)) customerCreated = now.minus(Duration.ofHours(1 + rnd.nextInt(48)));
            String[] product = weightedPlan(spec.catalogue(), rnd);
            int mrr = Integer.parseInt(product[1]);
            Instant subStart = customerCreated.plus(Duration.ofDays(rnd.nextInt(5)));
            if (subStart.isAfter(now)) subStart = customerCreated;
            double roll = rnd.nextDouble();
            String subStatus;
            Instant canceledAt = null;
            long ageDays = Duration.between(subStart, now).toDays();
            if (ageDays < 14 && roll < 0.5) {
                subStatus = "TRIALING";
            } else if (roll < 0.16 && ageDays > 45) {
                subStatus = "CANCELED";
                canceledAt = subStart.plus(Duration.ofDays(30 + rnd.nextInt((int) Math.max(1, ageDays - 30))));
                if (canceledAt.isAfter(now)) canceledAt = now.minus(Duration.ofDays(1));
            } else if (roll < 0.21) {
                subStatus = "PAST_DUE";
            } else {
                subStatus = "ACTIVE";
            }
            String customerStatus = switch (subStatus) {
                case "TRIALING" -> "TRIAL";
                case "CANCELED" -> "CHURNED";
                default -> "ACTIVE";
            };
            customers.add(new Object[] {customerId, orgId, first + " " + last, email, company, COUNTRIES[rnd.nextInt(COUNTRIES.length)],
                    customerStatus, rnd.nextInt(6) == 0 ? "Prefers invoices by email at month end." : null, ts(customerCreated)});
            UUID subId = UUID.randomUUID();
            subs.add(new Object[] {subId, orgId, customerId, product[0], mrr, subStatus, ts(subStart), canceledAt == null ? null : ts(canceledAt),
                    ts(subStart)});
            // Some long-standing customers add a second product later (expansion revenue).
            if ("ACTIVE".equals(subStatus) && ageDays > 120 && rnd.nextDouble() < 0.18) {
                String[] addOn = spec.catalogue()[rnd.nextInt(spec.catalogue().length)];
                Instant addOnStart = subStart.plus(Duration.ofDays(60 + rnd.nextInt((int) (ageDays - 60))));
                UUID addOnId = UUID.randomUUID();
                subs.add(new Object[] {addOnId, orgId, customerId, addOn[0], Integer.parseInt(addOn[1]), "ACTIVE", ts(addOnStart), null, ts(addOnStart)});
                monthlyInvoices(tenantInvoices, orgId, customerId, addOnId, Integer.parseInt(addOn[1]), addOnStart, null, "ACTIVE", now, rnd);
            }
            if (!"TRIALING".equals(subStatus)) {
                monthlyInvoices(tenantInvoices, orgId, customerId, subId, mrr, subStart, canceledAt, subStatus, now, rnd);
            }
            if (i < 6) {
                auditRow(orgId, owner, spec.ownerEmail(), "customer.created", "customer", customerId, "Added customer " + first + " " + last,
                        customerCreated);
            }
        }
        // Invoice numbers follow issue order within the tenant.
        tenantInvoices.sort(Comparator.comparing(r -> (Timestamp) r[7]));
        int number = 1001;
        for (Object[] row : tenantInvoices) {
            row[4] = "INV-" + number++;
            invoices.add(row);
        }
    }

    private void monthlyInvoices(List<Object[]> out, UUID orgId, UUID customerId, UUID subId, int amount, Instant start, Instant canceledAt,
            String status, Instant now, Random rnd) {
        Instant stop = canceledAt != null ? canceledAt : now;
        ZonedDateTime issued = ZonedDateTime.ofInstant(start, ZoneOffset.UTC);
        while (issued.toInstant().isBefore(stop)) {
            Instant issuedAt = issued.toInstant();
            Instant due = issuedAt.plus(Duration.ofDays(14));
            boolean recent = Duration.between(issuedAt, now).toDays() < 32;
            String invoiceStatus;
            Instant paidAt = null;
            if ("PAST_DUE".equals(status) && recent) {
                invoiceStatus = "OPEN";
            } else if (recent && rnd.nextDouble() < 0.45) {
                invoiceStatus = "OPEN";
            } else if (rnd.nextDouble() < 0.015) {
                invoiceStatus = "VOID";
            } else {
                invoiceStatus = "PAID";
                paidAt = issuedAt.plus(Duration.ofDays(rnd.nextInt(13))).plus(Duration.ofHours(rnd.nextInt(20)));
                if (paidAt.isAfter(now)) paidAt = now.minus(Duration.ofMinutes(30));
            }
            out.add(new Object[] {UUID.randomUUID(), orgId, customerId, subId, null, amount, invoiceStatus, ts(issuedAt), ts(due),
                    paidAt == null ? null : ts(paidAt)});
            issued = issued.plusMonths(1);
        }
    }

    private static String[] weightedPlan(String[][] catalogue, Random rnd) {
        double r = rnd.nextDouble();
        int idx = r < 0.45 ? 0 : r < 0.78 ? 1 : r < 0.94 ? Math.min(2, catalogue.length - 1) : catalogue.length - 1;
        return catalogue[idx];
    }

    // ------------------------------------------------------------------ rows

    private UUID user(String email, String name, String hash, String role, Instant created, Instant lastLogin) {
        UUID id = UUID.randomUUID();
        users.add(new Object[] {id, email, hash, name, role, ts(created), ts(lastLogin)});
        return id;
    }

    private UUID orgIdBySlug(String slug) {
        return orgs.stream().filter(o -> slug.equals(o[2])).map(o -> (UUID) o[0]).findFirst().orElseThrow();
    }

    private UUID userIdByEmail(String email) {
        return users.stream().filter(u -> email.equals(u[1])).map(u -> (UUID) u[0]).findFirst().orElseThrow();
    }

    private void auditRow(UUID orgId, UUID actor, String email, String action, String targetType, UUID target, String summary, Instant at) {
        audit.add(new Object[] {UUID.randomUUID(), orgId, actor, email, action, targetType, target == null ? null : target.toString(), summary,
                ts(at)});
    }

    private void notification(UUID orgId, UUID userId, String type, String title, String body, String link, Instant at, boolean read) {
        notifications.add(new Object[] {UUID.randomUUID(), orgId, userId, type, title, body, link, read ? ts(at.plus(Duration.ofHours(2))) : null, ts(at)});
    }

    private void write() {
        jdbc.batchUpdate("insert into users (id, email, password_hash, full_name, platform_role, created_at, updated_at, last_login_at) "
                + "values (?, ?, ?, ?, ?, ?, now(), ?)", users);
        jdbc.batchUpdate("insert into organizations (id, name, slug, status, plan_id, subscription_status, trial_ends_at, current_period_end, "
                + "billing_email, stripe_customer_id, stripe_subscription_id, demo, created_at, updated_at) "
                + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, true, ?, now())", orgs);
        jdbc.batchUpdate("insert into memberships (id, organization_id, user_id, role, created_at) values (?, ?, ?, ?, ?)", members);
        jdbc.batchUpdate("insert into customers (id, organization_id, name, email, company, country, status, notes, created_at, updated_at) "
                + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", customers.stream().map(r -> append(r, r[8])).toList());
        jdbc.batchUpdate("insert into customer_subscriptions (id, organization_id, customer_id, plan_name, mrr_cents, status, started_at, "
                + "canceled_at, created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?)", subs);
        jdbc.batchUpdate("insert into invoices (id, organization_id, customer_id, subscription_id, number, amount_cents, status, issued_at, "
                + "due_at, paid_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", invoices);
        jdbc.batchUpdate("insert into billing_invoices (id, organization_id, number, description, amount_cents, status, period_start, period_end, "
                + "issued_at, paid_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", billing);
        jdbc.batchUpdate("insert into usage_daily (organization_id, metric, day, quantity) values (?, ?, ?, ?)", usage);
        jdbc.batchUpdate("insert into audit_events (id, organization_id, actor_user_id, actor_email, action, target_type, target_id, summary, "
                + "created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?)", audit);
        jdbc.batchUpdate("insert into notifications (id, organization_id, user_id, type, title, body, link, read_at, created_at) "
                + "values (?, ?, ?, ?, ?, ?, ?, ?, ?)", notifications);
        jdbc.batchUpdate("insert into invitations (id, organization_id, email, role, token_hash, invited_by, status, expires_at, created_at) "
                + "values (?, ?, ?, ?, ?, ?, 'PENDING', ?, ?)", invitations);
        log.info("Demo seed: {} organizations, {} users, {} customers, {} subscriptions, {} invoices, {} platform invoices", orgs.size(),
                users.size(), customers.size(), subs.size(), invoices.size(), billing.size());
    }

    private static Object[] append(Object[] row, Object value) {
        Object[] out = java.util.Arrays.copyOf(row, row.length + 1);
        out[row.length] = value;
        return out;
    }

    private static Instant nextAnniversary(Instant created, Instant now) {
        ZonedDateTime t = ZonedDateTime.ofInstant(created.plus(Duration.ofDays(14)), ZoneOffset.UTC);
        while (!t.toInstant().isAfter(now)) t = t.plusMonths(1);
        return t.toInstant();
    }

    private static String capitalize(String code) {
        return code.charAt(0) + code.substring(1).toLowerCase();
    }

    private static Timestamp ts(Instant instant) {
        return Timestamp.from(instant);
    }
}
