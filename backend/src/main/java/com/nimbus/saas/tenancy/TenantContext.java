package com.nimbus.saas.tenancy;

import java.util.UUID;
import java.util.concurrent.Callable;

/**
 * The organization the current request (or job) acts for. Hibernate reads it when a session opens
 * (see {@link TenantIdentifierResolver}) and scopes every {@code @TenantId} entity to it.
 *
 * <p>Fail-closed: with no tenant set, queries resolve to {@link #NONE}, which matches no rows.
 * Cross-tenant access requires an explicit {@link #asRoot(Callable)} block.
 */
public final class TenantContext {
    /** Matches no organization. Used when nothing is set, so a forgotten tenant can never leak data. */
    public static final UUID NONE = new UUID(0L, 0L);
    /** Explicit platform scope: Hibernate's tenant filter is bypassed. */
    public static final UUID ROOT = new UUID(-1L, -1L);

    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private TenantContext() {}

    public static UUID get() {
        return CURRENT.get();
    }

    public static UUID require() {
        UUID id = CURRENT.get();
        if (id == null || id.equals(NONE) || id.equals(ROOT)) {
            throw new IllegalStateException("No organization selected for this request");
        }
        return id;
    }

    public static void set(UUID organizationId) {
        CURRENT.set(organizationId);
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** Runs {@code work} for {@code organizationId}, restoring the previous tenant afterwards. */
    public static <T> T as(UUID organizationId, Callable<T> work) {
        UUID previous = CURRENT.get();
        CURRENT.set(organizationId);
        try {
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    public static <T> T asRoot(Callable<T> work) {
        return as(ROOT, work);
    }

    public static void asRoot(Runnable work) {
        as(ROOT, () -> {
            work.run();
            return null;
        });
    }
}
