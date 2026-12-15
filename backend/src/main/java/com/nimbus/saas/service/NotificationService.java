package com.nimbus.saas.service;

import com.nimbus.saas.domain.Membership;
import com.nimbus.saas.domain.Notification;
import com.nimbus.saas.domain.Role;
import com.nimbus.saas.repo.MembershipRepository;
import com.nimbus.saas.repo.NotificationRepository;
import com.nimbus.saas.tenancy.TenantContext;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** In-app notifications, fanned out to the organization members holding the given roles. */
@Service
public class NotificationService {
    public static final List<Role> ADMINS = List.of(Role.OWNER, Role.ADMIN);
    public static final List<Role> EVERYONE = List.of(Role.OWNER, Role.ADMIN, Role.MEMBER, Role.VIEWER);

    private final NotificationRepository notifications;
    private final MembershipRepository memberships;

    public NotificationService(NotificationRepository notifications, MembershipRepository memberships) {
        this.notifications = notifications;
        this.memberships = memberships;
    }

    public void notify(UUID organizationId, List<Role> roles, String type, String title, String body, String link) {
        List<Membership> recipients = memberships.findByOrganizationIdAndRoleIn(organizationId, roles);
        TenantContext.as(organizationId, () -> {
            for (Membership m : recipients) {
                Notification n = new Notification();
                n.setOrganizationId(organizationId);
                n.setUserId(m.getUserId());
                n.setType(type);
                n.setTitle(title);
                n.setBody(body);
                n.setLink(link);
                notifications.save(n);
            }
            return null;
        });
    }
}
