package com.nimbus.saas.web;

import com.nimbus.saas.service.ActivityService;
import com.nimbus.saas.service.AnalyticsService;
import com.nimbus.saas.web.dto.AnalyticsDtos.Overview;
import com.nimbus.saas.web.dto.CommonDtos.AuditView;
import com.nimbus.saas.web.dto.CommonDtos.NotificationView;
import com.nimbus.saas.web.dto.CommonDtos.UnreadCount;
import com.nimbus.saas.web.dto.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Analytics, audit log & notifications")
@SecurityRequirement(name = "bearer")
public class InsightsController {
    private final AnalyticsService analytics;
    private final ActivityService activity;

    public InsightsController(AnalyticsService analytics, ActivityService activity) {
        this.analytics = analytics;
        this.activity = activity;
    }

    @GetMapping("/api/analytics/overview")
    @PreAuthorize("hasAuthority('ANALYTICS_READ')")
    @Operation(summary = "Revenue KPIs and monthly series computed from this organization's data (cached; invalidated on writes)")
    public Overview overview(@RequestParam(defaultValue = "12") int months) {
        return analytics.overview(months);
    }

    @GetMapping("/api/audit")
    @PreAuthorize("hasAuthority('AUDIT_READ')")
    @Operation(summary = "This organization's audit log; action is a prefix (customer) or exact (customer.created)")
    public PageResponse<AuditView> audit(@RequestParam(required = false) String q, @RequestParam(required = false) String action,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return activity.organizationAudit(q, action, from, to, page, size);
    }

    @GetMapping("/api/notifications")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public PageResponse<NotificationView> notifications(@RequestParam(defaultValue = "false") boolean unread,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return activity.notifications(unread, page, size);
    }

    @GetMapping("/api/notifications/unread-count")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public UnreadCount unread() {
        return activity.unread();
    }

    @PostMapping("/api/notifications/{id}/read")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public NotificationView markRead(@PathVariable UUID id) {
        return activity.markRead(id);
    }

    @PostMapping("/api/notifications/read-all")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public UnreadCount markAllRead() {
        return activity.markAllRead();
    }
}
