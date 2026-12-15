package com.nimbus.saas.repo;

import com.nimbus.saas.domain.Notification;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {
    Page<Notification> findByOrganizationIdAndUserIdOrderByCreatedAtDesc(UUID organizationId, UUID userId, Pageable pageable);

    Page<Notification> findByOrganizationIdAndUserIdAndReadAtIsNullOrderByCreatedAtDesc(UUID organizationId, UUID userId,
            Pageable pageable);

    long countByOrganizationIdAndUserIdAndReadAtIsNull(UUID organizationId, UUID userId);

    Optional<Notification> findByIdAndOrganizationIdAndUserId(UUID id, UUID organizationId, UUID userId);

    boolean existsByOrganizationIdAndTypeAndCreatedAtAfter(UUID organizationId, String type, Instant after);

    @Modifying
    @Query("update Notification n set n.readAt = :now where n.organizationId = :org and n.userId = :user and n.readAt is null")
    int markAllRead(UUID org, UUID user, Instant now);
}
