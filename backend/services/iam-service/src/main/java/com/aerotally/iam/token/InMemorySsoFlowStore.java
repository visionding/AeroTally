package com.aerotally.iam.token;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Process-local single-use OIDC flow state, used by the memory profile and tests.
 */
@Component
@Profile("memory")
public class InMemorySsoFlowStore implements SsoFlowStore {

    private record Entry<T>(T value, long expiresAtNanos) {
    }

    private final Map<String, Entry<Authorization>> authorizations = new ConcurrentHashMap<>();
    private final Map<String, Entry<Ticket>> tickets = new ConcurrentHashMap<>();
    private final LongSupplier ticker;

    public InMemorySsoFlowStore() {
        this(System::nanoTime);
    }

    InMemorySsoFlowStore(LongSupplier ticker) {
        this.ticker = ticker;
    }

    @Override
    public void storeAuthorization(String state, Authorization authorization, Duration ttl) {
        if (isBlank(state) || authorization == null || !positive(ttl)) {
            return;
        }
        authorizations.put(state, new Entry<>(authorization, ticker.getAsLong() + ttl.toNanos()));
    }

    @Override
    public Authorization consumeAuthorization(String state) {
        return consume(authorizations, state);
    }

    @Override
    public void storeTicket(String ticket, Ticket value, Duration ttl) {
        if (isBlank(ticket) || value == null || !positive(ttl)) {
            return;
        }
        tickets.put(ticket, new Entry<>(value, ticker.getAsLong() + ttl.toNanos()));
    }

    @Override
    public Ticket consumeTicket(String ticket) {
        return consume(tickets, ticket);
    }

    private <T> T consume(Map<String, Entry<T>> map, String key) {
        if (isBlank(key)) {
            return null;
        }
        Entry<T> entry = map.remove(key);
        if (entry == null || entry.expiresAtNanos() <= ticker.getAsLong()) {
            return null;
        }
        return entry.value();
    }

    private static boolean positive(Duration ttl) {
        return ttl != null && !ttl.isZero() && !ttl.isNegative();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
