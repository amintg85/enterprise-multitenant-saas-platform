package com.nimbus.saas.domain;

import java.util.EnumSet;
import java.util.Set;

/** Organization roles and the permissions each one grants. Enforced with {@code @PreAuthorize} on every endpoint. */
public enum Role {
    OWNER(EnumSet.allOf(Permission.class)),
    ADMIN(EnumSet.complementOf(EnumSet.of(Permission.BILLING_MANAGE, Permission.ORG_DELETE))),
    MEMBER(EnumSet.of(Permission.ORG_READ, Permission.MEMBERS_READ, Permission.CUSTOMERS_READ, Permission.CUSTOMERS_WRITE,
            Permission.INVOICES_READ, Permission.INVOICES_WRITE, Permission.ANALYTICS_READ)),
    VIEWER(EnumSet.of(Permission.ORG_READ, Permission.MEMBERS_READ, Permission.CUSTOMERS_READ, Permission.INVOICES_READ,
            Permission.ANALYTICS_READ));

    private final Set<Permission> permissions;

    Role(Set<Permission> permissions) {
        this.permissions = permissions;
    }

    public Set<Permission> permissions() {
        return permissions;
    }

    public boolean has(Permission permission) {
        return permissions.contains(permission);
    }

    /** Roles a member holding {@code this} may assign to others (no one but an owner can create owners). */
    public boolean canAssign(Role target) {
        return this == OWNER || (this == ADMIN && target != OWNER);
    }
}
