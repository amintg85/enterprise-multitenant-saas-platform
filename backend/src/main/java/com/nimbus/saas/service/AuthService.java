package com.nimbus.saas.service;

import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.demo.DemoDataSeeder;
import com.nimbus.saas.domain.Enums.SubscriptionStatus;
import com.nimbus.saas.domain.Membership;
import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.Plan;
import com.nimbus.saas.domain.RefreshToken;
import com.nimbus.saas.domain.Role;
import com.nimbus.saas.domain.User;
import com.nimbus.saas.repo.MembershipRepository;
import com.nimbus.saas.repo.OrganizationRepository;
import com.nimbus.saas.repo.PlanRepository;
import com.nimbus.saas.repo.RefreshTokenRepository;
import com.nimbus.saas.repo.UserRepository;
import com.nimbus.saas.security.JwtService;
import com.nimbus.saas.web.dto.AuthDtos.MembershipView;
import com.nimbus.saas.web.dto.AuthDtos.OrganizationView;
import com.nimbus.saas.web.dto.AuthDtos.RegisterRequest;
import com.nimbus.saas.web.dto.AuthDtos.SessionResponse;
import com.nimbus.saas.web.dto.AuthDtos.UserView;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    static final int MAX_FAILED_LOGINS = 5;
    static final Duration LOCKOUT = Duration.ofMinutes(15);
    static final Duration TRIAL = Duration.ofDays(14);
    /**
     * Two tabs (or a retried request) can refresh with the same cookie at almost the same moment. A token rotated
     * this recently is treated as such a race and rotated again within its family; older reuse is treated as theft.
     */
    static final Duration REUSE_GRACE = Duration.ofSeconds(20);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final OrganizationRepository organizations;
    private final MembershipRepository memberships;
    private final PlanRepository plans;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwords;
    private final JwtService jwt;
    private final AuditService audit;
    private final NotificationService notifications;
    private final AppProperties props;
    private final Clock clock;
    /** Compared against when the email is unknown so that response time does not reveal which accounts exist. */
    private final String dummyHash;

    public AuthService(UserRepository users, OrganizationRepository organizations, MembershipRepository memberships, PlanRepository plans,
            RefreshTokenRepository refreshTokens, PasswordEncoder passwords, JwtService jwt, AuditService audit,
            NotificationService notifications, AppProperties props, Clock clock) {
        this.users = users;
        this.organizations = organizations;
        this.memberships = memberships;
        this.plans = plans;
        this.refreshTokens = refreshTokens;
        this.passwords = passwords;
        this.jwt = jwt;
        this.audit = audit;
        this.notifications = notifications;
        this.props = props;
        this.clock = clock;
        this.dummyHash = passwords.encode("timing-equaliser-" + UUID.randomUUID());
    }

    /** A session plus the raw refresh token, which the controller puts in an HttpOnly cookie and never in the body. */
    public record Issued(SessionResponse session, String refreshToken) {}

    public record ClientInfo(String ip, String userAgent) {}

    // ------------------------------------------------------------------ login / register

    @Transactional(noRollbackFor = ApiException.class)
    public Issued login(String rawEmail, String password, ClientInfo client) {
        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        Optional<User> found = users.findByEmailForUpdate(email);
        Instant now = clock.instant();
        if (found.isEmpty()) {
            passwords.matches(password, dummyHash);
            throw invalidCredentials();
        }
        User user = found.get();
        verifyCredentials(user, password);
        UUID orgId = memberships.findByUserIdOrderByCreatedAt(user.getId()).stream().findFirst().map(Membership::getOrganizationId).orElse(null);
        audit.record(orgId, user.getId(), user.getEmail(), "auth.login", "user", user.getId(), user.getFullName() + " signed in", Map.of());
        return startSession(user, orgId, UUID.randomUUID(), client);
    }

    /** Caller holds the user row lock; failed attempts commit through noRollbackFor on the entry point. */
    void verifyCredentials(User user, String password) {
        Instant now = clock.instant();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            passwords.matches(password, dummyHash);
            audit.record(null, user.getId(), user.getEmail(), "auth.login_blocked", "user", user.getId(),
                    "Sign-in attempt while the account is temporarily locked", Map.of());
            throw invalidCredentials();
        }
        boolean publishedPassword = props.production() && DemoDataSeeder.DEMO_PASSWORD.equals(password);
        if (!passwords.matches(password, user.getPasswordHash()) || !user.isActive() || publishedPassword) {
            int failures = user.getFailedLogins() + 1;
            if (failures >= MAX_FAILED_LOGINS) {
                user.setLockedUntil(now.plus(LOCKOUT));
                user.setFailedLogins(0);
                audit.record(null, user.getId(), user.getEmail(), "auth.account_locked", "user", user.getId(),
                        "Account locked for 15 minutes after " + MAX_FAILED_LOGINS + " failed sign-ins", Map.of());
            } else {
                user.setFailedLogins(failures);
            }
            audit.record(null, user.getId(), user.getEmail(), "auth.login_failed", "user", user.getId(), "Failed sign-in", Map.of());
            throw invalidCredentials();
        }
        user.setFailedLogins(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
    }

    @Transactional
    public Issued register(RegisterRequest request, ClientInfo client) {
        validatePassword(request.password(), request.email());
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmail(email)) {
            throw ApiException.conflict("An account with this email already exists. Sign in instead.");
        }
        User user = new User();
        user.setEmail(email);
        user.setFullName(request.fullName().trim());
        user.setPasswordHash(passwords.encode(request.password()));
        user.setLastLoginAt(clock.instant());
        users.save(user);

        Plan starter = plans.findByCode("STARTER").orElseThrow();
        Organization org = new Organization();
        org.setName(request.organizationName().trim());
        org.setSlug(uniqueSlug(request.organizationName()));
        org.setPlanId(starter.getId());
        org.setSubscriptionStatus(SubscriptionStatus.TRIALING);
        org.setTrialEndsAt(clock.instant().plus(TRIAL));
        org.setBillingEmail(email);
        organizations.save(org);
        memberships.save(new Membership(org.getId(), user.getId(), Role.OWNER));

        audit.record(org.getId(), user.getId(), email, "organization.created", "organization", org.getId(),
                "Created organization " + org.getName() + " (14-day Starter trial)", Map.of("plan", "STARTER"));
        notifications.notify(org.getId(), List.of(Role.OWNER), "welcome", "Welcome to Nimbus",
                "Your 14-day trial has started. Invite your team and add your first customers.", "/customers");
        return startSession(user, org.getId(), UUID.randomUUID(), client);
    }

    // ------------------------------------------------------------------ refresh token rotation

    /**
     * Rotates a refresh token. Presenting a token that was already rotated is treated as theft: the whole
     * session family is revoked, which signs out both the attacker and the legitimate client.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Issued refresh(String rawToken, ClientInfo client) {
        if (rawToken == null || rawToken.isBlank()) {
            throw sessionExpired();
        }
        Instant now = clock.instant();
        UUID ownerId = refreshTokens.findUserIdByTokenHash(sha256(rawToken)).orElseThrow(AuthService::sessionExpired);
        User user = users.findForUpdate(ownerId).filter(User::isActive).orElseThrow(AuthService::sessionExpired);
        RefreshToken token = refreshTokens.findForUpdate(sha256(rawToken)).orElseThrow(AuthService::sessionExpired);
        boolean concurrentRefresh = token.getRevokedAt() != null && token.getReplacedBy() != null
                && token.getRevokedAt().isAfter(now.minus(REUSE_GRACE));
        if (token.getRevokedAt() != null && !concurrentRefresh) {
            int revoked = refreshTokens.revokeFamily(token.getFamilyId(), now);
            User owner = users.findById(token.getUserId()).orElse(null);
            audit.record(token.getOrganizationId(), token.getUserId(), owner == null ? null : owner.getEmail(), "auth.refresh_reuse_detected",
                    "user", token.getUserId(), "A rotated refresh token was reused; the session was revoked", Map.of("revokedTokens", revoked));
            throw sessionExpired();
        }
        if (token.getExpiresAt().isBefore(now)) {
            throw sessionExpired();
        }
        UUID orgId = token.getOrganizationId();
        if (orgId != null && memberships.findByOrganizationIdAndUserId(orgId, user.getId()).isEmpty()) {
            orgId = memberships.findByUserIdOrderByCreatedAt(user.getId()).stream().findFirst().map(Membership::getOrganizationId).orElse(null);
        }
        String raw = randomToken();
        RefreshToken next = persistRefreshToken(user.getId(), orgId, token.getFamilyId(), raw, client);
        if (!concurrentRefresh) {
            token.setRevokedAt(now);
            token.setReplacedBy(next.getId());
        }
        JwtService.AccessToken access = jwt.issue(user.getId(), orgId);
        return new Issued(buildSession(access.value(), access.expiresAt(), user, orgId), raw);
    }

    @Transactional
    public void logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        refreshTokens.findByTokenHash(sha256(rawToken)).ifPresent(token -> {
            users.findForUpdate(token.getUserId()).orElseThrow(AuthService::sessionExpired);
            refreshTokens.revokeFamily(token.getFamilyId(), clock.instant());
        });
    }

    /** Re-issues the session for another organization the user belongs to (the old refresh family is closed). */
    @Transactional
    public Issued switchOrganization(UUID userId, UUID organizationId, String rawRefreshToken, ClientInfo client) {
        User user = users.findForUpdate(userId).filter(User::isActive).orElseThrow(AuthService::sessionExpired);
        if (memberships.findByOrganizationIdAndUserId(organizationId, userId).isEmpty()) {
            throw ApiException.notFound("Organization");
        }
        RefreshToken current = validSessionToken(userId, rawRefreshToken);
        refreshTokens.revokeFamily(current.getFamilyId(), clock.instant());
        audit.record(organizationId, userId, user.getEmail(), "auth.switch_organization", "organization", organizationId,
                user.getFullName() + " switched to this organization", Map.of());
        return startSession(user, organizationId, UUID.randomUUID(), client);
    }

    // ------------------------------------------------------------------ account

    @Transactional
    public void changePassword(UUID userId, String current, String next, String rawRefreshToken) {
        User user = users.findForUpdate(userId).orElseThrow(AuthService::sessionExpired);
        if (!passwords.matches(current, user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Incorrect password", "Your current password is incorrect.", "wrong_password");
        }
        validatePassword(next, user.getEmail());
        user.setPasswordHash(passwords.encode(next));
        // Sign out every other device; keep the session that made the change.
        Optional<RefreshToken> currentToken = rawRefreshToken == null ? Optional.empty() : refreshTokens.findForUpdate(sha256(rawRefreshToken));
        if (currentToken.filter(t -> t.getUserId().equals(userId) && t.getRevokedAt() == null
                && t.getExpiresAt().isAfter(clock.instant())).isPresent()) {
            refreshTokens.revokeOtherSessions(userId, currentToken.get().getFamilyId(), clock.instant());
        } else {
            refreshTokens.revokeAllForUser(userId, clock.instant());
        }
        audit.record("account.password_changed", "user", userId, user.getFullName() + " changed their password; other sessions were signed out", Map.of());
    }

    @Transactional
    public UserView updateProfile(UUID userId, String fullName) {
        User user = users.findById(userId).orElseThrow(AuthService::sessionExpired);
        user.setFullName(fullName.trim());
        audit.record("account.profile_updated", "user", userId, "Updated profile name", Map.of());
        return new UserView(user.getId(), user.getEmail(), user.getFullName(), user.isSuperAdmin());
    }

    @Transactional(readOnly = true)
    public SessionResponse describe(UUID userId, UUID organizationId) {
        User user = users.findById(userId).orElseThrow(AuthService::sessionExpired);
        return buildSession(null, null, user, organizationId);
    }

    // ------------------------------------------------------------------ helpers

    private RefreshToken validSessionToken(UUID userId, String raw) {
        if (raw == null || raw.isBlank()) throw sessionExpired();
        RefreshToken token = refreshTokens.findForUpdate(sha256(raw)).orElseThrow(AuthService::sessionExpired);
        if (!token.getUserId().equals(userId) || token.getRevokedAt() != null || !token.getExpiresAt().isAfter(clock.instant())) {
            throw sessionExpired();
        }
        return token;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    Issued startSession(User user, UUID organizationId, UUID familyId, ClientInfo client) {
        String raw = randomToken();
        persistRefreshToken(user.getId(), organizationId, familyId, raw, client);
        JwtService.AccessToken access = jwt.issue(user.getId(), organizationId);
        return new Issued(buildSession(access.value(), access.expiresAt(), user, organizationId), raw);
    }

    private RefreshToken persistRefreshToken(UUID userId, UUID organizationId, UUID familyId, String raw, ClientInfo client) {
        RefreshToken token = new RefreshToken();
        token.setUserId(userId);
        token.setOrganizationId(organizationId);
        token.setFamilyId(familyId);
        token.setTokenHash(sha256(raw));
        token.setExpiresAt(clock.instant().plus(props.jwt().refreshTtl()));
        token.setIp(client == null ? null : client.ip());
        token.setUserAgent(client == null || client.userAgent() == null ? null : truncate(client.userAgent(), 255));
        return refreshTokens.save(token);
    }

    SessionResponse buildSession(String accessToken, Instant expiresAt, User user, UUID organizationId) {
        List<Membership> mine = memberships.findByUserIdOrderByCreatedAt(user.getId());
        List<MembershipView> views = mine.stream()
                .map(m -> new MembershipView(m.getOrganizationId(),
                        organizations.findById(m.getOrganizationId()).map(Organization::getName).orElse("?"), m.getRole().name()))
                .toList();
        OrganizationView orgView = null;
        Role role = null;
        if (organizationId != null) {
            Organization org = organizations.findById(organizationId).orElseThrow();
            Plan plan = plans.findById(org.getPlanId()).orElseThrow();
            orgView = new OrganizationView(org.getId(), org.getName(), org.getSlug(), org.getStatus().name(), org.isDemo(), plan.getCode(),
                    plan.getName(), org.getSubscriptionStatus().name(), org.getTrialEndsAt());
            role = mine.stream().filter(m -> m.getOrganizationId().equals(organizationId)).findFirst().map(Membership::getRole).orElse(null);
        }
        List<String> permissions = role == null ? List.of() : role.permissions().stream().map(Enum::name).sorted().toList();
        return new SessionResponse(accessToken, expiresAt, new UserView(user.getId(), user.getEmail(), user.getFullName(), user.isSuperAdmin()),
                orgView, role == null ? null : role.name(), permissions, views);
    }

    /** 12–72 characters (bcrypt reads at most 72 bytes), mixing letters with digits or symbols, not containing the email. */
    public static void validatePassword(String password, String email) {
        int bytes = password.getBytes(StandardCharsets.UTF_8).length;
        if (password.length() < 12 || bytes > 72) {
            throw weak("Use between 12 and 72 characters.");
        }
        if (DemoDataSeeder.DEMO_PASSWORD.equalsIgnoreCase(password)) {
            throw weak("This is the published demo password. Choose a different one.");
        }
        boolean letter = password.chars().anyMatch(Character::isLetter);
        boolean other = password.chars().anyMatch(c -> !Character.isLetter(c));
        if (!letter || !other) {
            throw weak("Mix letters with numbers or symbols.");
        }
        String local = email == null ? "" : email.split("@")[0].toLowerCase(Locale.ROOT);
        if (local.length() >= 4 && password.toLowerCase(Locale.ROOT).contains(local)) {
            throw weak("Don't include your email address in your password.");
        }
    }

    private String uniqueSlug(String name) {
        String base = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (base.isBlank()) base = "org";
        base = truncate(base, 60);
        String slug = base;
        while (organizations.existsBySlug(slug)) {
            slug = base + "-" + Integer.toString(RANDOM.nextInt(46656, 1679616), 36);
        }
        return slug;
    }

    public static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Sign-in failed", "Invalid email or password.", "invalid_credentials");
    }

    static ApiException sessionExpired() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Session expired", "Please sign in again.", "session_expired");
    }

    private static ApiException weak(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "Weak password", detail, "weak_password");
    }
}
