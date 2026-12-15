package com.nimbus.saas.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AuthDtos {
    private AuthDtos() {}

    public record LoginRequest(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 128) String password) {}

    public record RegisterRequest(
            @NotBlank @Size(min = 2, max = 120) String fullName,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 12, max = 72) String password,
            @NotBlank @Size(min = 2, max = 120) String organizationName) {}

    public record SwitchRequest(@NotNull UUID organizationId) {}

    public record UserView(UUID id, String email, String fullName, boolean superAdmin) {}

    public record OrganizationView(UUID id, String name, String slug, String status, boolean demo, String planCode, String planName,
            String subscriptionStatus, Instant trialEndsAt) {}

    public record MembershipView(UUID organizationId, String organizationName, String role) {}

    /** Returned by login/register/refresh/switch (with a token) and by /me (token null). */
    public record SessionResponse(String accessToken, Instant expiresAt, UserView user, OrganizationView organization, String role,
            List<String> permissions, List<MembershipView> memberships) {}

    public record UpdateProfileRequest(@NotBlank @Size(min = 2, max = 120) String fullName) {}

    public record ChangePasswordRequest(@NotBlank @Size(max = 128) String currentPassword,
            @NotBlank @Size(min = 12, max = 72) String newPassword) {}
}
