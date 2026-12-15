package com.nimbus.saas.service;

import com.nimbus.saas.domain.Membership;
import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.Role;
import com.nimbus.saas.domain.User;
import com.nimbus.saas.repo.MembershipRepository;
import com.nimbus.saas.repo.OrganizationRepository;
import com.nimbus.saas.repo.RefreshTokenRepository;
import com.nimbus.saas.repo.UserRepository;
import com.nimbus.saas.security.AuthenticatedUser;
import com.nimbus.saas.security.CurrentUser;
import com.nimbus.saas.tenancy.TenantContext;
import com.nimbus.saas.web.dto.OrgDtos.MemberView;
import com.nimbus.saas.web.dto.OrgDtos.OrganizationDetail;
import com.nimbus.saas.web.dto.OrgDtos.UpdateOrganizationRequest;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrganizationService {
    private final OrganizationRepository organizations;
    private final MembershipRepository memberships;
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final AuditService audit;
    private final NotificationService notifications;
    private final Clock clock;
    private final com.nimbus.saas.billing.PaymentGateway gateway;

    public OrganizationService(OrganizationRepository organizations, MembershipRepository memberships, UserRepository users,
            RefreshTokenRepository refreshTokens, AuditService audit, NotificationService notifications, Clock clock,
            com.nimbus.saas.billing.PaymentGateway gateway) {
        this.organizations = organizations;
        this.memberships = memberships;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.audit = audit;
        this.notifications = notifications;
        this.clock = clock;
        this.gateway = gateway;
    }

    @Transactional(readOnly = true)
    public OrganizationDetail get() {
        return toDetail(current());
    }

    @Transactional
    public OrganizationDetail update(UpdateOrganizationRequest request) {
        Organization org = current();
        String before = org.getName();
        org.setName(request.name().trim());
        if (request.billingEmail() != null && !request.billingEmail().isBlank()) {
            org.setBillingEmail(request.billingEmail().trim().toLowerCase(Locale.ROOT));
        }
        audit.record("organization.updated", "organization", org.getId(), "Updated organization settings",
                Map.of("previousName", before, "name", org.getName()));
        return toDetail(org);
    }

    /** Permanently deletes the organization and (via ON DELETE CASCADE) all of its data. Requires typing its name. */
    @Transactional
    public void delete(String confirmName) {
        Organization org = organizations.findForUpdate(TenantContext.require()).orElseThrow();
        if (org.isDemo()) {
            throw ApiException.forbidden("Demo organizations can't be deleted. Create your own organization to try this.");
        }
        if (!org.getName().equals(confirmName == null ? null : confirmName.trim())) {
            throw ApiException.badRequest("Type the organization name exactly to confirm deletion.");
        }
        AuthenticatedUser actor = CurrentUser.get();
        // The audit row of a deleted tenant would cascade away with it, so record it at platform level.
        audit.record(null, actor.userId(), actor.email(), "organization.deleted", "organization", org.getId(),
                actor.fullName() + " deleted organization " + org.getName(), Map.of("slug", org.getSlug()));
        gateway.cancelImmediately(org);
        organizations.delete(org);
    }

    @Transactional(readOnly = true)
    public List<MemberView> members() {
        UUID orgId = TenantContext.require();
        List<Membership> list = memberships.findByOrganizationIdOrderByCreatedAt(orgId);
        Map<UUID, User> byId = users.findAllById(list.stream().map(Membership::getUserId).toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return list.stream().map(m -> toView(m, byId.get(m.getUserId()))).toList();
    }

    @Transactional
    public MemberView changeRole(UUID membershipId, Role newRole) {
        AuthenticatedUser actor = CurrentUser.get();
        organizations.findForUpdate(actor.organizationId()).orElseThrow();
        requireCurrentManager(actor);
        Membership target = memberships.findByIdAndOrganizationId(membershipId, actor.organizationId())
                .orElseThrow(() -> ApiException.notFound("Member"));
        if (!actor.role().canAssign(newRole) || !actor.role().canAssign(target.getRole())) {
            throw ApiException.forbidden("Only an owner can grant or change the Owner role.");
        }
        if (target.getRole() == Role.OWNER && newRole != Role.OWNER) {
            requireAnotherOwner(actor.organizationId());
        }
        Role previous = target.getRole();
        target.setRole(newRole);
        User user = users.findById(target.getUserId()).orElseThrow();
        audit.record("member.role_changed", "membership", target.getId(),
                "Changed " + user.getEmail() + " from " + previous + " to " + newRole, Map.of("from", previous.name(), "to", newRole.name()));
        return toView(target, user);
    }

    @Transactional
    public void remove(UUID membershipId) {
        AuthenticatedUser actor = CurrentUser.get();
        organizations.findForUpdate(actor.organizationId()).orElseThrow();
        requireCurrentManager(actor);
        Membership target = memberships.findByIdAndOrganizationId(membershipId, actor.organizationId())
                .orElseThrow(() -> ApiException.notFound("Member"));
        if (target.getUserId().equals(actor.userId())) {
            throw ApiException.badRequest("Use \"Leave organization\" to remove yourself.");
        }
        if (!actor.role().canAssign(target.getRole())) {
            throw ApiException.forbidden("Only an owner can remove another owner.");
        }
        removeMembership(target, actor, "member.removed");
    }

    @Transactional
    public void leave() {
        AuthenticatedUser actor = CurrentUser.get();
        organizations.findForUpdate(actor.organizationId()).orElseThrow();
        Membership mine = memberships.findByOrganizationIdAndUserId(actor.organizationId(), actor.userId())
                .orElseThrow(() -> ApiException.notFound("Membership"));
        removeMembership(mine, actor, "member.left");
    }

    private void removeMembership(Membership target, AuthenticatedUser actor, String action) {
        if (target.getRole() == Role.OWNER) {
            requireAnotherOwner(target.getOrganizationId());
        }
        User user = users.findForUpdate(target.getUserId()).orElseThrow();
        memberships.delete(target);
        // Their sessions for this organization end now; the JWT filter rejects the access token on the next request.
        refreshTokens.revokeForOrganization(user.getId(), target.getOrganizationId(), clock.instant());
        audit.record(action, "membership", target.getId(),
                (action.equals("member.left") ? user.getEmail() + " left the organization" : "Removed " + user.getEmail()),
                Map.of("role", target.getRole().name()));
        notifications.notify(target.getOrganizationId(), NotificationService.ADMINS, "member.removed", "Team member removed",
                user.getFullName() + " no longer has access" + (action.equals("member.left") ? " (left)." : " (removed by " + actor.fullName() + ")."),
                "/team");
    }

    private void requireAnotherOwner(UUID orgId) {
        if (memberships.countByOrganizationIdAndRole(orgId, Role.OWNER) <= 1) {
            throw ApiException.conflict("An organization needs at least one owner. Make someone else an owner first.");
        }
    }

    private void requireCurrentManager(AuthenticatedUser actor) {
        Membership current = memberships.findByOrganizationIdAndUserId(actor.organizationId(), actor.userId())
                .orElseThrow(() -> ApiException.forbidden("You are no longer a member."));
        if (!current.getRole().has(com.nimbus.saas.domain.Permission.MEMBERS_MANAGE)
                || current.getRole() != actor.role()) throw ApiException.forbidden("Your role changed. Retry the request.");
    }

    private Organization current() {
        return organizations.findById(TenantContext.require()).orElseThrow(() -> ApiException.notFound("Organization"));
    }

    static OrganizationDetail toDetail(Organization org) {
        return new OrganizationDetail(org.getId(), org.getName(), org.getSlug(), org.getStatus().name(), org.getBillingEmail(), org.isDemo(),
                org.getCreatedAt());
    }

    static MemberView toView(Membership m, User u) {
        return new MemberView(m.getId(), m.getUserId(), u == null ? "" : u.getEmail(), u == null ? "" : u.getFullName(), m.getRole().name(),
                m.getCreatedAt(), u == null ? null : u.getLastLoginAt());
    }
}
