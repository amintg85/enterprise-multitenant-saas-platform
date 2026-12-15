package com.nimbus.saas.web;

import com.nimbus.saas.service.ActivityService;
import com.nimbus.saas.service.AdminService;
import com.nimbus.saas.web.dto.AdminDtos.PlatformOverview;
import com.nimbus.saas.web.dto.AdminDtos.TenantDetail;
import com.nimbus.saas.web.dto.AdminDtos.TenantRow;
import com.nimbus.saas.web.dto.CommonDtos.AuditView;
import com.nimbus.saas.web.dto.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Platform console. SecurityConfig restricts /api/admin/** to PLATFORM_ADMIN; the annotation repeats it. */
@RestController
@Tag(name = "Platform admin")
@SecurityRequirement(name = "bearer")
@PreAuthorize("hasAuthority('PLATFORM_ADMIN')")
public class AdminController {
    private final AdminService admin;
    private final ActivityService activity;

    public AdminController(AdminService admin, ActivityService activity) {
        this.admin = admin;
        this.activity = activity;
    }

    public record SuspendRequest(@Size(max = 300) String reason) {}

    @GetMapping("/api/admin/overview")
    @Operation(summary = "Platform KPIs, monthly signups / MRR / revenue, plan mix and top usage")
    public PlatformOverview overview() {
        return admin.overview();
    }

    @GetMapping("/api/admin/tenants")
    @Operation(summary = "Tenants; status = TRIALING|ACTIVE|PAST_DUE|CANCELED|SUSPENDED")
    public PageResponse<TenantRow> tenants(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
            @RequestParam(required = false) String plan, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @RequestParam(required = false) String sort) {
        return admin.tenants(q, status, plan, page, size, sort);
    }

    @GetMapping("/api/admin/tenants/{id}")
    public TenantDetail tenant(@PathVariable UUID id) {
        return admin.tenant(id);
    }

    @PostMapping("/api/admin/tenants/{id}/suspend")
    public ResponseEntity<Void> suspend(@PathVariable UUID id, @jakarta.validation.Valid @RequestBody(required = false) SuspendRequest body) {
        admin.setSuspended(id, true, body == null ? null : body.reason());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/admin/tenants/{id}/reactivate")
    public ResponseEntity<Void> reactivate(@PathVariable UUID id) {
        admin.setSuspended(id, false, null);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/admin/audit")
    public PageResponse<AuditView> audit(@RequestParam(required = false) UUID organizationId, @RequestParam(required = false) String q,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return activity.platformAudit(organizationId, q, action, from, to, page, size);
    }
}
