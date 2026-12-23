package com.aerotally.common.security.jwt;

/**
 * JWT claim and audience names shared by token issuers and resource servers.
 */
public final class JwtClaims {

    public static final String ISSUER = "at-iam";
    public static final String AUDIENCE = "at-api";
    public static final String AUDIENCE_TENANT_SELECT = "at-tenant-select";

    public static final String TENANT_ID = "tenantId";
    public static final String TENANT_CODE = "tenantCode";
    public static final String ROLES = "roles";
    public static final String PERMISSIONS = "permissions";
    public static final String PLATFORM_ADMIN = "isPlatformAdmin";
    public static final String TOKEN_VERSION = "ver";
    public static final String MEMBERSHIP_IDS = "membershipIds";

    private JwtClaims() {
    }
}
