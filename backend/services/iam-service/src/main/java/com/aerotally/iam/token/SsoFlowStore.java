package com.aerotally.iam.token;

import java.time.Duration;

/**
 * Short-lived, single-use state for the OIDC authorization-code flow and callback-to-SPA ticket exchange.
 */
public interface SsoFlowStore {

    record Authorization(String providerCode, String nonce, String codeVerifier) {
    }

    record Ticket(String email, String providerCode) {
    }

    void storeAuthorization(String state, Authorization authorization, Duration ttl);

    Authorization consumeAuthorization(String state);

    void storeTicket(String ticket, Ticket value, Duration ttl);

    Ticket consumeTicket(String ticket);
}
