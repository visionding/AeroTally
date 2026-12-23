package com.aerotally.common.security.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Expected JWT issuer and audience for access tokens.
 */
@ConfigurationProperties(prefix = "aerotally.security")
public class SecurityProperties {

    private String issuer = "at-iam";
    private String audience = "at-api";

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public String getAudience() {
        return audience;
    }

    public void setAudience(String audience) {
        this.audience = audience;
    }
}
