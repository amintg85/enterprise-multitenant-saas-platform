package com.nimbus.saas.repo;

import com.nimbus.saas.domain.Enums.InvitationStatus;
import com.nimbus.saas.domain.Invitation;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvitationRepository extends JpaRepository<Invitation, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select i from Invitation i where i.id = :id")
    Optional<Invitation> findForUpdate(UUID id);

    @org.springframework.data.jpa.repository.Query("select i.organizationId from Invitation i where i.tokenHash = :hash")
    Optional<UUID> findOrganizationIdByTokenHash(String hash);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select i from Invitation i where i.tokenHash = :hash")
    Optional<Invitation> findByTokenHashForUpdate(String hash);
    List<Invitation> findByOrganizationIdAndStatusOrderByCreatedAtDesc(UUID organizationId, InvitationStatus status);

    Optional<Invitation> findByTokenHash(String tokenHash);

    Optional<Invitation> findByOrganizationIdAndEmailAndStatus(UUID organizationId, String email, InvitationStatus status);

    long countByOrganizationIdAndStatus(UUID organizationId, InvitationStatus status);
}
