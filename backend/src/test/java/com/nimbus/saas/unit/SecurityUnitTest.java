package com.nimbus.saas.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.nimbus.saas.billing.DemoGateway;
import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.domain.Permission;
import com.nimbus.saas.domain.Role;
import com.nimbus.saas.security.JwtService;
import com.nimbus.saas.security.RateLimiter;
import com.nimbus.saas.service.ApiException;
import com.nimbus.saas.service.AuthService;
import com.nimbus.saas.service.Params;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.net.Webhook;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class SecurityUnitTest {
    static final String SECRET = "unit-test-secret-0123456789abcdef0123456789";

    static AppProperties props(String env, String jwtSecret, boolean seed, boolean secureCookie, String stripeKey, String webhookSecret) {
        return new AppProperties(env, "http://localhost", List.of(), new AppProperties.Jwt(jwtSecret, "nimbus", Duration.ofMinutes(15),
                Duration.ofDays(14)), new AppProperties.Cookie(secureCookie, "nimbus_rt"),
                new AppProperties.Stripe(stripeKey, webhookSecret, false, "whsec_demo", Map.of()), new AppProperties.Demo(seed),
                new AppProperties.RateLimit(10, 100), new AppProperties.Mail("x@y.z", false));
    }

    @Test
    void jwtRoundTripsAndRejectsTamperingExpiryAndForeignAudience() {
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        JwtService jwt = new JwtService(props("test", SECRET, false, false, null, null), Clock.fixed(t0, ZoneOffset.UTC));
        UUID user = UUID.randomUUID();
        UUID org = UUID.randomUUID();
        JwtService.AccessToken token = jwt.issue(user, org);
        assertThat(token.expiresAt()).isEqualTo(t0.plus(Duration.ofMinutes(15)));
        assertThat(jwt.verify(token.value())).isEqualTo(new JwtService.Claimset(user, org));

        String[] parts = token.value().split("\\.");
        assertThatThrownBy(() -> jwt.verify(parts[0] + "." + parts[1] + "." + parts[2].substring(1) + "A")).isInstanceOf(JwtException.class);
        // "alg: none" tokens are refused.
        assertThatThrownBy(() -> jwt.verify(parts[0] + "." + parts[1] + ".")).isInstanceOf(JwtException.class);

        JwtService later = new JwtService(props("test", SECRET, false, false, null, null),
                Clock.fixed(t0.plus(Duration.ofMinutes(16)), ZoneOffset.UTC));
        assertThatThrownBy(() -> later.verify(token.value())).isInstanceOf(JwtException.class);

        String otherAudience = Jwts.builder().issuer("nimbus").audience().add("someone-else").and().subject(user.toString())
                .expiration(Date.from(t0.plus(Duration.ofHours(1)))).signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
        assertThatThrownBy(() -> jwt.verify(otherAudience)).isInstanceOf(JwtException.class);
        JwtService otherKey = new JwtService(props("test", SECRET.replace('0', '9'), false, false, null, null), Clock.fixed(t0, ZoneOffset.UTC));
        assertThatThrownBy(() -> otherKey.verify(token.value())).isInstanceOf(JwtException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rateLimiterEnforcesWindowAndFallsBackToMemoryWhenRedisIsDown() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.increment(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        RateLimiter limiter = new RateLimiter(redis);
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire("k", 3, Duration.ofMinutes(1))).isTrue();
        }
        assertThat(limiter.tryAcquire("k", 3, Duration.ofMinutes(1))).isFalse();
        assertThat(limiter.tryAcquire("other", 3, Duration.ofMinutes(1))).isTrue();
    }

    @Test
    void startupGuardsRefuseUnsafeProductionConfiguration() throws Exception {
        var validate = Class.forName("com.nimbus.saas.config.StartupGuards").getDeclaredMethod("validate", AppProperties.class);
        validate.setAccessible(true);
        String strong = "prod-secret-" + "x".repeat(40);
        validate.invoke(null, props("production", strong, false, true, "sk_test_123", "whsec_1"));
        assertThatThrownBy(() -> invoke(validate, props("production", "short", false, true, null, null))).hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> invoke(validate, props("production", "dev-only-" + "x".repeat(40), false, true, "sk_test_1", "whsec_1")))
                .hasMessageContaining("real app.jwt.secret");
        assertThatThrownBy(() -> invoke(validate, props("production", strong, true, true, "sk_test_1", "whsec_1"))).hasMessageContaining("Demo data");
        assertThatThrownBy(() -> invoke(validate, props("production", strong, false, false, "sk_test_1", "whsec_1"))).hasMessageContaining("secure cookies");
        assertThatThrownBy(() -> invoke(validate, props("production", strong, false, true, null, null))).hasMessageContaining("requires Stripe");
        assertThatThrownBy(() -> invoke(validate, props("production", strong, false, true, "sk_test_1", ""))).hasMessageContaining("webhook");
        assertThatThrownBy(() -> invoke(validate, props("local", strong, false, false, "sk_live_1", null))).hasMessageContaining("Live Stripe");
        assertThatThrownBy(() -> invoke(validate, props("local", strong, false, false, "rk_live_1", null))).hasMessageContaining("Live Stripe");
    }

    private static void invoke(java.lang.reflect.Method m, AppProperties p) throws Throwable {
        try {
            m.invoke(null, p);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause();
        }
    }

    @Test
    void passwordPolicy() {
        AuthService.validatePassword("Correct-horse-42!", "maya@lumen.example");
        assertThatThrownBy(() -> AuthService.validatePassword("Short-1", "a@b.c")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> AuthService.validatePassword("onlylettersherexx", "a@b.c")).hasMessageContaining("Mix");
        assertThatThrownBy(() -> AuthService.validatePassword("123456789012345", "a@b.c")).hasMessageContaining("Mix");
        assertThatThrownBy(() -> AuthService.validatePassword("mayachen-2026-ok", "mayachen@lumen.example")).hasMessageContaining("email");
        assertThatThrownBy(() -> AuthService.validatePassword("Nimbus-demo-2026!", "a@b.c")).hasMessageContaining("published demo password");
        // bcrypt only reads 72 bytes; longer (multi-byte) input is refused rather than silently truncated.
        assertThatThrownBy(() -> AuthService.validatePassword("é".repeat(40) + "1", "a@b.c")).hasMessageContaining("72");
    }

    @Test
    void roleMatrix() {
        assertThat(Role.OWNER.permissions()).containsAll(Set.of(Permission.values()));
        assertThat(Role.ADMIN.has(Permission.BILLING_MANAGE)).isFalse();
        assertThat(Role.ADMIN.has(Permission.ORG_DELETE)).isFalse();
        assertThat(Role.ADMIN.has(Permission.MEMBERS_MANAGE)).isTrue();
        assertThat(Role.MEMBER.has(Permission.CUSTOMERS_WRITE)).isTrue();
        assertThat(Role.MEMBER.has(Permission.AUDIT_READ)).isFalse();
        assertThat(Role.VIEWER.permissions()).noneMatch(p -> p.name().endsWith("WRITE") || p.name().endsWith("MANAGE"));
        assertThat(Role.OWNER.canAssign(Role.OWNER)).isTrue();
        assertThat(Role.ADMIN.canAssign(Role.OWNER)).isFalse();
        assertThat(Role.ADMIN.canAssign(Role.MEMBER)).isTrue();
        assertThat(Role.MEMBER.canAssign(Role.VIEWER)).isFalse();
    }

    @Test
    void demoSignaturesAreVerifiedByStripesOwnVerifier() throws Exception {
        String payload = "{\"id\":\"evt_1\"}";
        long now = Instant.now().getEpochSecond();
        assertThat(Webhook.Signature.verifyHeader(payload, DemoGateway.sign(payload, "whsec_x", now), "whsec_x", 300)).isTrue();
        assertThatThrownBy(() -> Webhook.Signature.verifyHeader(payload, DemoGateway.sign(payload, "whsec_y", now), "whsec_x", 300))
                .isInstanceOf(SignatureVerificationException.class);
    }

    @Test
    void paramsAllowListSortsAndEscapeLikePatterns() {
        assertThat(Params.likePattern("50%_off\\")).isEqualTo("%50\\%\\_off\\\\%");
        assertThat(Params.page(0, 10_000, null, Set.of("name"), org.springframework.data.domain.Sort.unsorted()).getPageSize()).isEqualTo(100);
        assertThatThrownBy(() -> Params.page(0, 10, "secret", Set.of("name"), org.springframework.data.domain.Sort.unsorted()))
                .isInstanceOf(ApiException.class);
        assertThat(Params.parse(Role.class, " viewer ", "role")).isEqualTo(Role.VIEWER);
        assertThatThrownBy(() -> Params.parse(Role.class, "god", "role")).isInstanceOf(ApiException.class);
    }
}
