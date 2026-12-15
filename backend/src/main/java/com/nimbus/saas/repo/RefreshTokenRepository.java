package com.nimbus.saas.repo;

import com.nimbus.saas.domain.RefreshToken;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {
    Optional<RefreshToken> findByTokenHash(String hash);

    @Query("select t.userId from RefreshToken t where t.tokenHash = :hash")
    Optional<UUID> findUserIdByTokenHash(String hash);
    /** Row lock so two concurrent refreshes with the same token cannot both rotate it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from RefreshToken t where t.tokenHash = :hash")
    Optional<RefreshToken> findForUpdate(String hash);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now, t.replacedBy = null where t.familyId = :family")
    int revokeFamily(UUID family, Instant now);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now, t.replacedBy = null where t.userId = :user")
    int revokeAllForUser(UUID user, Instant now);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now, t.replacedBy = null where t.userId = :user and t.familyId <> :keep")
    int revokeOtherSessions(UUID user, UUID keep, Instant now);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now, t.replacedBy = null where t.userId = :user and t.organizationId = :org")
    int revokeForOrganization(UUID user, UUID org, Instant now);

    @Modifying
    @Query("delete from RefreshToken t where t.expiresAt < :cutoff")
    int deleteExpired(Instant cutoff);
}
