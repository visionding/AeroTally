package com.aerotally.iam.client;

import com.aerotally.iam.config.MonitorProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Probes each configured service's Actuator health endpoint with a short timeout.
 * Failures never propagate: a missing or slow service is reported as DOWN.
 */
@Component
public class ServiceHealthClient {

    private final HttpClient httpClient;
    private final Duration timeout;
    private final List<MonitorProperties.ServiceTarget> targets;

    public ServiceHealthClient(MonitorProperties properties) {
        this.timeout = properties.getTimeout() == null || properties.getTimeout().isNegative()
                ? Duration.ofMillis(500) : properties.getTimeout();
        this.targets = properties.getServices() == null ? List.of() : List.copyOf(properties.getServices());
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public List<ServiceHealth> probeAll() {
        List<ServiceHealth> results = new ArrayList<>();
        for (MonitorProperties.ServiceTarget target : targets) {
            results.add(probe(target));
        }
        return results;
    }

    private ServiceHealth probe(MonitorProperties.ServiceTarget target) {
        String name = target.getName() == null || target.getName().isBlank() ? "unknown" : target.getName();
        OffsetDateTime checkedAt = OffsetDateTime.now(ZoneOffset.UTC);
        long started = System.nanoTime();
        String baseUrl = target.getBaseUrl() == null ? "" : target.getBaseUrl().trim();
        if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/actuator/health"))
                    .timeout(timeout)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            int latencyMs = elapsedMs(started);
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                return new ServiceHealth(name, "UP", latencyMs, checkedAt, null);
            }
            if (status >= 500) {
                return new ServiceHealth(name, "DOWN", latencyMs, checkedAt, "HTTP " + status);
            }
            return new ServiceHealth(name, "DEGRADED", latencyMs, checkedAt, "HTTP " + status);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new ServiceHealth(name, "DOWN", elapsedMs(started), checkedAt, "probe interrupted");
        } catch (RuntimeException | java.io.IOException ex) {
            return new ServiceHealth(name, "DOWN", elapsedMs(started), checkedAt, ex.getClass().getSimpleName());
        }
    }

    private static int elapsedMs(long startedNanos) {
        long millis = (System.nanoTime() - startedNanos) / 1_000_000L;
        return millis > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) Math.max(0L, millis);
    }

    public record ServiceHealth(String name, String status, Integer latencyMs, OffsetDateTime checkedAt,
                                String detail) {
    }
}
