package com.nimbus.saas.security;

import com.nimbus.saas.domain.Permission;
import com.nimbus.saas.domain.Role;
import java.util.UUID;

/**
 * The principal for an authenticated API request. {@code organizationId}/{@code role} are null for a super
 * admin without an organization membership (platform console only).
 */
public record AuthenticatedUser(UUID userId, String email, String fullName, UUID organizationId, Role role, boolean superAdmin) {
    public boolean can(Permission permission) {
        return role != null && role.has(permission);
    }
}
