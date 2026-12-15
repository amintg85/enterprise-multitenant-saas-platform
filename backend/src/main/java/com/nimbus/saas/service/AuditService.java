package com.nimbus.saas.service;

import com.nimbus.saas.domain.AuditEvent;
import com.nimbus.saas.repo.AuditEventRepository;
import com.nimbus.saas.security.AuthenticatedUser;
import com.nimbus.saas.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Writes audit events inside the caller's transaction, so an audited change and its record commit together. */
@Service
public class AuditService {
    private final AuditEventRepository events;

    public AuditService(AuditEventRepository events) {
        this.events = events;
    }

    /** Records an action by the current user in their current organization. */
    public void record(String action, String targetType, Object targetId, String summary, Map<String, Object> metadata) {
        AuthenticatedUser user = CurrentUser.orNull();
        record(user == null ? null : user.organizationId(), user == null ? null : user.userId(), user == null ? "system" : user.email(),
                action, targetType, targetId, summary, metadata);
    }

    public void record(UUID organizationId, UUID actorId, String actorEmail, String action, String targetType, Object targetId,
            String summary, Map<String, Object> metadata) {
        AuditEvent event = new AuditEvent();
        event.setOrganizationId(organizationId);
        event.setActorUserId(actorId);
        event.setActorEmail(actorEmail);
        event.setAction(action);
        event.setTargetType(targetType);
        event.setTargetId(targetId == null ? null : targetId.toString());
        event.setSummary(summary.length() > 500 ? summary.substring(0, 500) : summary);
        event.setMetadata(metadata == null ? Map.of() : metadata);
        event.setRequestId(MDC.get("requestId"));
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest request = attrs.getRequest();
            event.setIp(request.getRemoteAddr());
        }
        events.save(event);
    }
}
