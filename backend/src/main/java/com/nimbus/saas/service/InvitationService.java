package com.nimbus.saas.service;

import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.domain.Enums.InvitationStatus;
import com.nimbus.saas.domain.Invitation;
import com.nimbus.saas.domain.Membership;
import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.Plan;
import com.nimbus.saas.domain.Role;
import com.nimbus.saas.domain.User;
import com.nimbus.saas.repo.InvitationRepository;
import com.nimbus.saas.repo.MembershipRepository;
import com.nimbus.saas.repo.OrganizationRepository;
import com.nimbus.saas.repo.PlanRepository;
import com.nimbus.saas.repo.UserRepository;
import com.nimbus.saas.security.AuthenticatedUser;
import com.nimbus.saas.security.CurrentUser;
import com.nimbus.saas.tenancy.TenantContext;
import com.nimbus.saas.web.dto.OrgDtos.AcceptInvitationRequest;
import com.nimbus.saas.web.dto.OrgDtos.InvitationCreated;
import com.nimbus.saas.web.dto.OrgDtos.InvitationPreview;
import com.nimbus.saas.web.dto.OrgDtos.InvitationView;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Team invitations. The token is a 256-bit random value shown once (email + the inviter's screen); only its
 * SHA-256 is stored. Accepting as an existing account additionally requires that account's password, so a
 * leaked link alone never yields a session.
 */
@Service
public class InvitationService {
    static final Duration VALIDITY = Duration.ofDays(7);

    private final InvitationRepository invitations;
    private final MembershipRepository memberships;
    private final OrganizationRepository organizations;
    private final PlanRepository plans;
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final AuthService auth;
    private final AuditService audit;
    private final NotificationService notifications;
    private final MailService mail;
    private final AppProperties props;
    private final Clock clock;

    public InvitationService(InvitationRepository invitations, MembershipRepository memberships, OrganizationRepository organizations,
            PlanRepository plans, UserRepository users, PasswordEncoder passwords, AuthService auth, AuditService audit,
            NotificationService notifications, MailService mail, AppProperties props, Clock clock) {
        this.invitations = invitations;
        this.memberships = memberships;
        this.organizations = organizations;
        this.plans = plans;
        this.users = users;
        this.passwords = passwords;
        this.auth = auth;
        this.audit = audit;
        this.notifications = notifications;
        this.mail = mail;
        this.props = props;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<InvitationView> pending() {
        UUID orgId = TenantContext.require();
        return invitations.findByOrganizationIdAndStatusOrderByCreatedAtDesc(orgId, InvitationStatus.PENDING).stream().map(this::toView)
                .toList();
    }

    @Transactional
    public InvitationCreated invite(String rawEmail, Role role) {
        AuthenticatedUser actor = CurrentUser.get();
        UUID orgId = actor.organizationId();
        if (role == Role.OWNER) {
            throw ApiException.badRequest("Invite people as Admin, Member or Viewer; an owner can promote them after they join.");
        }
        if (!actor.role().canAssign(role)) {
            throw ApiException.forbidden("Your role can't invite people with this role.");
        }
        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        users.findByEmail(email).ifPresent(u -> {
            if (memberships.findByOrganizationIdAndUserId(orgId, u.getId()).isPresent()) {
                throw ApiException.conflict(email + " is already a member of this organization.");
            }
        });
        if (invitations.findByOrganizationIdAndEmailAndStatus(orgId, email, InvitationStatus.PENDING).isPresent()) {
            throw ApiException.conflict("An invitation for " + email + " is already pending. Resend it instead.");
        }
        Organization org = organizations.findForUpdate(orgId).orElseThrow();
        Entitlements.requireWritable(org, clock);
        Plan plan = plans.findById(org.getPlanId()).orElseThrow();
        long seats = memberships.countByOrganizationId(orgId) + invitations.countByOrganizationIdAndStatus(orgId, InvitationStatus.PENDING);
        if (seats >= plan.getSeatLimit()) {
            throw ApiException.planLimit("The " + plan.getName() + " plan includes " + plan.getSeatLimit()
                    + " seats (members plus pending invitations). Upgrade to invite more people.");
        }
        Invitation invitation = new Invitation();
        invitation.setOrganizationId(orgId);
        invitation.setEmail(email);
        invitation.setRole(role);
        invitation.setInvitedBy(actor.userId());
        invitation.setStatus(InvitationStatus.PENDING);
        String token = AuthService.randomToken();
        invitation.setTokenHash(AuthService.sha256(token));
        invitation.setExpiresAt(clock.instant().plus(VALIDITY));
        invitations.save(invitation);
        audit.record("invitation.created", "invitation", invitation.getId(), "Invited " + email + " as " + role, Map.of("role", role.name()));
        return deliver(invitation, token, org, actor);
    }

    @Transactional
    public InvitationCreated resend(UUID id) {
        AuthenticatedUser actor = CurrentUser.get();
        organizations.findForUpdate(actor.organizationId()).orElseThrow();
        Invitation invitation = Scoped.require(invitations.findForUpdate(id), "Invitation");
        if (invitation.getStatus() != InvitationStatus.PENDING) {
            throw ApiException.conflict("Only pending invitations can be resent.");
        }
        String token = AuthService.randomToken();
        invitation.setTokenHash(AuthService.sha256(token)); // the previous link stops working
        invitation.setExpiresAt(clock.instant().plus(VALIDITY));
        audit.record("invitation.resent", "invitation", invitation.getId(), "Resent the invitation to " + invitation.getEmail(), Map.of());
        return deliver(invitation, token, organizations.findById(actor.organizationId()).orElseThrow(), actor);
    }

    @Transactional
    public void revoke(UUID id) {
        organizations.findForUpdate(TenantContext.require()).orElseThrow();
        Invitation invitation = Scoped.require(invitations.findForUpdate(id), "Invitation");
        if (invitation.getStatus() != InvitationStatus.PENDING) {
            throw ApiException.conflict("This invitation is no longer pending.");
        }
        invitation.setStatus(InvitationStatus.REVOKED);
        audit.record("invitation.revoked", "invitation", invitation.getId(), "Revoked the invitation to " + invitation.getEmail(), Map.of());
    }

    // -------------------------------------------------------------- public (token-based); callers run these as root

    @Transactional(readOnly = true)
    public InvitationPreview preview(String token) {
        Invitation invitation = byToken(token);
        Organization org = organizations.findById(invitation.getOrganizationId()).orElseThrow();
        return new InvitationPreview(org.getName(), invitation.getEmail(), invitation.getRole().name(), invitation.getStatus().name(),
                invitation.isExpired(clock.instant()), users.existsByEmail(invitation.getEmail()));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public AuthService.Issued accept(String token, AcceptInvitationRequest request, AuthService.ClientInfo client) {
        if (token == null || token.length() < 20 || token.length() > 100) throw ApiException.notFound("Invitation");
        UUID invitedOrg = invitations.findOrganizationIdByTokenHash(AuthService.sha256(token))
                .orElseThrow(() -> ApiException.notFound("Invitation"));
        Organization org = organizations.findForUpdate(invitedOrg).orElseThrow();
        Entitlements.requireWritable(org, clock);
        if (org.getStatus() == com.nimbus.saas.domain.Enums.OrgStatus.SUSPENDED) throw ApiException.forbidden("Organization suspended.");
        Invitation invitation = invitations.findByTokenHashForUpdate(AuthService.sha256(token))
                .orElseThrow(() -> ApiException.notFound("Invitation"));
        if (invitation.getStatus() != InvitationStatus.PENDING) {
            throw ApiException.conflict("This invitation has already been " + invitation.getStatus().name().toLowerCase(Locale.ROOT) + ".");
        }
        if (invitation.isExpired(clock.instant())) {
            throw new ApiException(HttpStatus.GONE, "Invitation expired", "Ask an administrator to resend the invitation.", "expired");
        }
        if (request == null || request.password() == null || request.password().isBlank()) {
            throw ApiException.badRequest("Enter a password.");
        }
        User user = users.findByEmailForUpdate(invitation.getEmail()).orElse(null);
        boolean created = false;
        if (user == null) {
            if (request.fullName() == null || request.fullName().isBlank()) {
                throw ApiException.badRequest("Enter your full name.");
            }
            AuthService.validatePassword(request.password(), invitation.getEmail());
            user = new User();
            user.setEmail(invitation.getEmail());
            user.setFullName(request.fullName().trim());
            user.setPasswordHash(passwords.encode(request.password()));
            users.save(user);
            created = true;
        } else {
            auth.verifyCredentials(user, request.password());
        }
        UUID orgId = invitation.getOrganizationId();
        if (memberships.findByOrganizationIdAndUserId(orgId, user.getId()).isEmpty()) {
            memberships.save(new Membership(orgId, user.getId(), invitation.getRole()));
        }
        invitation.setStatus(InvitationStatus.ACCEPTED);
        invitation.setAcceptedAt(clock.instant());
        user.setLastLoginAt(clock.instant());
        audit.record(orgId, user.getId(), user.getEmail(), "invitation.accepted", "invitation", invitation.getId(),
                user.getFullName() + " joined as " + invitation.getRole() + (created ? " (new account)" : ""), Map.of("role", invitation.getRole().name()));
        notifications.notify(orgId, NotificationService.ADMINS, "member.joined", "New team member",
                user.getFullName() + " accepted the invitation and joined as " + invitation.getRole() + ".", "/team");
        return auth.startSession(user, orgId, UUID.randomUUID(), client);
    }

    private Invitation byToken(String token) {
        if (token == null || token.length() < 20 || token.length() > 100) {
            throw ApiException.notFound("Invitation");
        }
        return invitations.findByTokenHash(AuthService.sha256(token)).orElseThrow(() -> ApiException.notFound("Invitation"));
    }

    private InvitationCreated deliver(Invitation invitation, String token, Organization org, AuthenticatedUser actor) {
        String url = props.frontendUrl().replaceAll("/+$", "") + "/invite/" + token;
        boolean sent = mail.send(invitation.getEmail(), actor.fullName() + " invited you to " + org.getName() + " on Nimbus",
                """
                Hi,

                %s invited you to join %s on Nimbus as %s.

                Accept the invitation (valid for 7 days):
                %s

                If you weren't expecting this, you can ignore this email.
                """.formatted(actor.fullName(), org.getName(), invitation.getRole().name().toLowerCase(Locale.ROOT), url));
        return new InvitationCreated(toView(invitation), url, sent);
    }

    private InvitationView toView(Invitation i) {
        String inviter = i.getInvitedBy() == null ? null : users.findById(i.getInvitedBy()).map(User::getFullName).orElse(null);
        return new InvitationView(i.getId(), i.getEmail(), i.getRole().name(), i.getStatus().name(), i.getExpiresAt(), i.getCreatedAt(),
                inviter);
    }
}
