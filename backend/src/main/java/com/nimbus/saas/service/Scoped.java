package com.nimbus.saas.service;

import com.nimbus.saas.domain.TenantScoped;
import com.nimbus.saas.tenancy.TenantContext;
import java.util.Optional;

/**
 * Defence in depth for loads by primary key: Hibernate's tenant filter scopes queries, and this re-checks
 * that a row fetched by id belongs to the organization of the current request. A row from another tenant
 * is reported as "not found", never as "forbidden", so ids cannot be probed across tenants.
 */
public final class Scoped {
    private Scoped() {}

    public static <T extends TenantScoped> T require(Optional<T> found, String what) {
        var org = TenantContext.require();
        return found.filter(e -> org.equals(e.getOrganizationId())).orElseThrow(() -> ApiException.notFound(what));
    }
}
