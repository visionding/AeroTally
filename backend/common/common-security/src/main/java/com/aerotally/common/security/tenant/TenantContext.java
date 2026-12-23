package com.aerotally.common.security.tenant;

import com.aerotally.common.security.auth.AuthUser;

/**
 * Request-scoped tenant identity. Populated only from a verified JWT, never from client headers.
 */
public final class TenantContext {

    private static final ThreadLocal<Context> HOLDER = new ThreadLocal<>();

    private TenantContext() {
    }

    public record Context(long userId, Long tenantId, String tenantCode, boolean platformAdmin) {
    }

    public static void set(AuthUser user) {
        HOLDER.set(new Context(user.userId(), user.tenantId(), user.tenantCode(), user.platformAdmin()));
    }

    public static Context current() {
        return HOLDER.get();
    }

    public static Long tenantId() {
        Context context = HOLDER.get();
        return context == null ? null : context.tenantId();
    }

    public static Long requireTenantId() {
        Long tenantId = tenantId();
        if (tenantId == null) {
            throw new IllegalStateException("No tenant bound to the current request");
        }
        return tenantId;
    }

    public static void clear() {
        HOLDER.remove();
    }
}
