package com.nimbus.saas.service;

import com.nimbus.saas.domain.AuditEvent;
import com.nimbus.saas.domain.Notification;
import com.nimbus.saas.repo.AuditEventRepository;
import com.nimbus.saas.repo.NotificationRepository;
import com.nimbus.saas.security.AuthenticatedUser;
import com.nimbus.saas.security.CurrentUser;
import com.nimbus.saas.tenancy.TenantContext;
import com.nimbus.saas.web.dto.CommonDtos.AuditView;
import com.nimbus.saas.web.dto.CommonDtos.NotificationView;
import com.nimbus.saas.web.dto.CommonDtos.UnreadCount;
import com.nimbus.saas.web.dto.PageResponse;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Audit log search (organization and platform scope) and the per-user notification inbox. */
@Service
public class ActivityService {
    private final AuditEventRepository auditEvents;
    private final NotificationRepository notifications;
    private final Clock clock;

    public ActivityService(AuditEventRepository auditEvents, NotificationRepository notifications, Clock clock) {
        this.auditEvents = auditEvents;
        this.notifications = notifications;
        this.clock = clock;
    }

    /** The current organization's audit log. */
    @Transactional(readOnly = true)
    public PageResponse<AuditView> organizationAudit(String q, String action, LocalDate from, LocalDate to, int page, int size) {
        return audit(TenantContext.require(), false, q, action, from, to, page, size);
    }

    /** Platform-wide audit log (super admin); {@code organizationId} optionally narrows it to one tenant. */
    @Transactional(readOnly = true)
    public PageResponse<AuditView> platformAudit(UUID organizationId, String q, String action, LocalDate from, LocalDate to, int page,
            int size) {
        return audit(organizationId, organizationId == null, q, action, from, to, page, size);
    }

    private PageResponse<AuditView> audit(UUID orgId, boolean allOrgs, String q, String action, LocalDate from, LocalDate to, int page,
            int size) {
        if (from != null && to != null && to.isBefore(from)) {
            throw ApiException.badRequest("'to' must be on or after 'from'.");
        }
        Specification<AuditEvent> spec = (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (!allOrgs) where.add(cb.equal(root.get("organizationId"), orgId));
            if (action != null && !action.isBlank()) {
                String a = action.trim().toLowerCase(java.util.Locale.ROOT);
                // "customer" matches every customer.* action; "customer.created" matches exactly.
                where.add(a.contains(".") ? cb.equal(root.get("action"), a) : cb.like(root.get("action"), a + ".%"));
            }
            if (q != null && !q.isBlank()) {
                String like = Params.likePattern(q);
                where.add(cb.or(cb.like(cb.lower(root.get("summary")), like, '\\'),
                        cb.like(cb.lower(cb.coalesce(root.get("actorEmail"), "")), like, '\\')));
            }
            if (from != null) where.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from.atStartOfDay().toInstant(ZoneOffset.UTC)));
            if (to != null) where.add(cb.lessThan(root.get("createdAt"), to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)));
            return cb.and(where.toArray(Predicate[]::new));
        };
        var pageable = Params.page(page, size, null, Set.of(), Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id")));
        return PageResponse.of(auditEvents.findAll(spec, pageable), ActivityService::toView);
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationView> notifications(boolean unreadOnly, int page, int size) {
        AuthenticatedUser me = CurrentUser.get();
        var pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, Params.MAX_PAGE_SIZE)));
        var result = unreadOnly
                ? notifications.findByOrganizationIdAndUserIdAndReadAtIsNullOrderByCreatedAtDesc(me.organizationId(), me.userId(), pageable)
                : notifications.findByOrganizationIdAndUserIdOrderByCreatedAtDesc(me.organizationId(), me.userId(), pageable);
        return PageResponse.of(result, ActivityService::toView);
    }

    @Transactional(readOnly = true)
    public UnreadCount unread() {
        AuthenticatedUser me = CurrentUser.get();
        return new UnreadCount(notifications.countByOrganizationIdAndUserIdAndReadAtIsNull(me.organizationId(), me.userId()));
    }

    @Transactional
    public NotificationView markRead(UUID id) {
        AuthenticatedUser me = CurrentUser.get();
        Notification n = notifications.findByIdAndOrganizationIdAndUserId(id, me.organizationId(), me.userId())
                .orElseThrow(() -> ApiException.notFound("Notification"));
        if (n.getReadAt() == null) n.setReadAt(clock.instant());
        return toView(n);
    }

    @Transactional
    public UnreadCount markAllRead() {
        AuthenticatedUser me = CurrentUser.get();
        notifications.markAllRead(me.organizationId(), me.userId(), clock.instant());
        return new UnreadCount(0);
    }

    static AuditView toView(AuditEvent e) {
        return new AuditView(e.getId(), e.getOrganizationId(), e.getActorEmail(), e.getAction(), e.getTargetType(), e.getTargetId(),
                e.getSummary(), e.getMetadata(), e.getIp(), e.getRequestId(), e.getCreatedAt());
    }

    static NotificationView toView(Notification n) {
        return new NotificationView(n.getId(), n.getType(), n.getTitle(), n.getBody(), n.getLink(), n.getReadAt() != null, n.getCreatedAt());
    }
}
