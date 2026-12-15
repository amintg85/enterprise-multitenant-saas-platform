package com.nimbus.saas.web.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class CommonDtos {
    private CommonDtos() {}

    public record AuditView(UUID id, UUID organizationId, String actorEmail, String action, String targetType, String targetId,
            String summary, Map<String, Object> metadata, String ip, String requestId, Instant createdAt) {}

    public record NotificationView(UUID id, String type, String title, String body, String link, boolean read, Instant createdAt) {}

    public record UnreadCount(long unread) {}
}
