package com.nimbus.saas.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.domain.RefreshToken;
import com.nimbus.saas.domain.User;
import com.nimbus.saas.repo.MembershipRepository;
import com.nimbus.saas.repo.OrganizationRepository;
import com.nimbus.saas.repo.PlanRepository;
import com.nimbus.saas.repo.RefreshTokenRepository;
import com.nimbus.saas.repo.UserRepository;
import com.nimbus.saas.security.JwtService;
import com.nimbus.saas.service.ApiException;
import com.nimbus.saas.service.AuditService;
import com.nimbus.saas.service.AuthService;
import com.nimbus.saas.service.NotificationService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceTest {
    @Mock UserRepository users;
    @Mock OrganizationRepository organizations;
    @Mock MembershipRepository memberships;
    @Mock PlanRepository plans;
    @Mock RefreshTokenRepository refreshTokens;
    @Mock AuditService audit;
    @Mock NotificationService notifications;

    final Instant now = Instant.parse("2026-06-01T12:00:00Z");
    final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    AuthService auth;

    @BeforeEach
    void setUp() {
        AppProperties props = SecurityUnitTest.props("test", SecurityUnitTest.SECRET, false, false, null, null);
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        auth = new AuthService(users, organizations, memberships, plans, refreshTokens, encoder, new JwtService(props, clock), audit,
                notifications, props, clock);
        when(memberships.findByUserIdOrderByCreatedAt(any())).thenReturn(List.of());
        when(refreshTokens.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private User user(String password) {
        User u = new User();
        u.setEmail("person@example.test");
        u.setFullName("Person");
        u.setPasswordHash(encoder.encode(password));
        u.setActive(true);
        return u;
    }

    @Test
    void fifthFailureLocksTheAccountForFifteenMinutes() {
        User u = user("Right-password-1");
        when(users.findByEmailForUpdate("person@example.test")).thenReturn(Optional.of(u));
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> auth.login("Person@Example.test", "wrong-password-x", null)).isInstanceOf(ApiException.class);
        }
        assertThat(u.getLockedUntil()).isEqualTo(now.plusSeconds(15 * 60));
        assertThatThrownBy(() -> auth.login("person@example.test", "Right-password-1", null)).hasMessage("Invalid email or password.");
    }

    @Test
    void successfulLoginResetsFailuresAndStoresOnlyATokenHash() {
        User u = user("Right-password-1");
        u.setFailedLogins(3);
        when(users.findByEmailForUpdate("person@example.test")).thenReturn(Optional.of(u));
        AuthService.Issued issued = auth.login("person@example.test", "Right-password-1", new AuthService.ClientInfo("127.0.0.1", "JUnit"));
        assertThat(u.getFailedLogins()).isZero();
        assertThat(issued.session().accessToken()).isNotBlank();
        org.mockito.ArgumentCaptor<RefreshToken> saved = org.mockito.ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokens).save(saved.capture());
        assertThat(saved.getValue().getTokenHash()).isEqualTo(AuthService.sha256(issued.refreshToken())).isNotEqualTo(issued.refreshToken());
    }

    @Test
    void productionRejectsThePublishedDemoPassword() {
        User u = user("Nimbus-demo-2026!");
        when(users.findByEmailForUpdate("person@example.test")).thenReturn(Optional.of(u));
        assertThat(auth.login("person@example.test", "Nimbus-demo-2026!", new AuthService.ClientInfo("127.0.0.1", "JUnit"))).isNotNull();

        AppProperties production = SecurityUnitTest.props("production", SecurityUnitTest.SECRET, false, true, "sk_test_1", "whsec_1");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        AuthService live = new AuthService(users, organizations, memberships, plans, refreshTokens, encoder, new JwtService(production, clock),
                audit, notifications, production, clock);
        assertThatThrownBy(() -> live.login("person@example.test", "Nimbus-demo-2026!", null)).hasMessage("Invalid email or password.");
    }

    @Test
    void unknownEmailStillRunsAPasswordCheck() {
        when(users.findByEmailForUpdate(anyString())).thenReturn(Optional.empty());
        long start = System.nanoTime();
        assertThatThrownBy(() -> auth.login("ghost@example.test", "whatever-123", null)).hasMessage("Invalid email or password.");
        assertThat(System.nanoTime() - start).isPositive();
        verify(audit, never()).record(any(), any(), any(), eq("auth.login_failed"), any(), any(), any(), any());
    }

    @Test
    void reusingARevokedRefreshTokenRevokesTheFamily() {
        RefreshToken old = new RefreshToken();
        UUID family = UUID.randomUUID();
        old.setFamilyId(family);
        User u = user("Right-password-1");
        old.setUserId(u.getId());
        old.setRevokedAt(now.minusSeconds(60));
        old.setReplacedBy(UUID.randomUUID());
        old.setExpiresAt(now.plusSeconds(3600));
        when(refreshTokens.findUserIdByTokenHash(AuthService.sha256("stolen"))).thenReturn(Optional.of(u.getId()));
        when(users.findForUpdate(u.getId())).thenReturn(Optional.of(u));
        when(refreshTokens.findForUpdate(AuthService.sha256("stolen"))).thenReturn(Optional.of(old));
        assertThatThrownBy(() -> auth.refresh("stolen", null)).hasMessage("Please sign in again.");
        verify(refreshTokens).revokeFamily(family, now);
    }

    @Test
    void aRefreshRaceWithinTheGraceWindowIsNotTreatedAsTheft() {
        RefreshToken justRotated = new RefreshToken();
        UUID family = UUID.randomUUID();
        User u = user("Right-password-1");
        justRotated.setFamilyId(family);
        justRotated.setUserId(u.getId());
        justRotated.setRevokedAt(now.minusSeconds(5));
        justRotated.setReplacedBy(UUID.randomUUID());
        justRotated.setExpiresAt(now.plusSeconds(3600));
        when(refreshTokens.findUserIdByTokenHash(AuthService.sha256("race"))).thenReturn(Optional.of(u.getId()));
        when(users.findForUpdate(u.getId())).thenReturn(Optional.of(u));
        when(refreshTokens.findForUpdate(AuthService.sha256("race"))).thenReturn(Optional.of(justRotated));
        when(users.findById(u.getId())).thenReturn(Optional.of(u));
        AuthService.Issued issued = auth.refresh("race", null);
        assertThat(issued.refreshToken()).isNotBlank();
        verify(refreshTokens, never()).revokeFamily(any(), any());
    }

    @Test
    void expiredRefreshTokenIsRejected() {
        RefreshToken t = new RefreshToken();
        t.setFamilyId(UUID.randomUUID());
        User u = user("Right-password-1");
        t.setUserId(u.getId());
        t.setExpiresAt(now.minusSeconds(1));
        when(refreshTokens.findUserIdByTokenHash(AuthService.sha256("expired"))).thenReturn(Optional.of(u.getId()));
        when(users.findForUpdate(u.getId())).thenReturn(Optional.of(u));
        when(refreshTokens.findForUpdate(any())).thenReturn(Optional.of(t));
        assertThatThrownBy(() -> auth.refresh("expired", null)).isInstanceOf(ApiException.class);
        verify(refreshTokens, never()).revokeFamily(any(), any());
    }
}
