package com.nimbus.saas.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class OrgDtos {
    private OrgDtos() {}

    public record OrganizationDetail(UUID id, String name, String slug, String status, String billingEmail, boolean demo,
            Instant createdAt) {}

    public record UpdateOrganizationRequest(@NotBlank @Size(min = 2, max = 120) String name,
            @Email @Size(max = 254) String billingEmail) {}

    public record DeleteOrganizationRequest(@NotBlank String confirmName) {}

    public record MemberView(UUID id, UUID userId, String email, String fullName, String role, Instant joinedAt, Instant lastLoginAt) {}

    public record ChangeRoleRequest(@NotNull String role) {}

    public record InviteRequest(@NotBlank @Email @Size(max = 254) String email, @NotNull String role) {}

    public record InvitationView(UUID id, String email, String role, String status, Instant expiresAt, Instant createdAt,
            String invitedBy) {}

    /** Returned once when an invitation is created or resent; the link is never retrievable again. */
    public record InvitationCreated(InvitationView invitation, String acceptUrl, boolean emailSent) {}

    public record InvitationPreview(String organizationName, String email, String role, String status, boolean expired,
            boolean accountExists) {}

    public record AcceptInvitationRequest(@Size(min = 2, max = 120) String fullName, @Size(min = 12, max = 72) String password) {}
}
