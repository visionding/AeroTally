package com.aerotally.iam.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Fetches tenant flight-plan counts and recent plans from flightplan-service internal API.
 * Degrades to an empty, unavailable snapshot rather than failing the workspace page.
 */
@Component
public class TenantPlanStatsClient {

    private static final Logger log = LoggerFactory.getLogger(TenantPlanStatsClient.class);

    private final RestClient flightplanRestClient;

    public TenantPlanStatsClient(@Qualifier("flightplanRestClient") RestClient flightplanRestClient) {
        this.flightplanRestClient = flightplanRestClient;
    }

    public PlanStats fetch(String tenantPublicId) {
        try {
            Envelope<StatsDto> response = flightplanRestClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/internal/v1/tenant-plan-stats")
                            .queryParam("tenantId", tenantPublicId)
                            .build())
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (response == null || response.data() == null) {
                return PlanStats.unavailable();
            }
            StatsDto data = response.data();
            CountsDto counts = data.counts();
            List<RecentPlanDto> recent = data.recentPlans() == null ? List.of() : data.recentPlans();
            return new PlanStats(
                    counts == null || counts.draft() == null ? 0 : counts.draft(),
                    counts == null || counts.calculated() == null ? 0 : counts.calculated(),
                    recent.stream().map(item -> new RecentPlan(item.id(), item.planNo(), item.origin(),
                            item.destination(), item.etdUtc(), item.status(), item.createdAt())).toList(),
                    true);
        } catch (RestClientResponseException | ResourceAccessException ex) {
            log.warn("Failed to fetch tenant plan stats from flightplan-service: {}", ex.getMessage());
            return PlanStats.unavailable();
        }
    }

    public record PlanStats(int draft, int calculated, List<RecentPlan> recentPlans, boolean available) {
        public static PlanStats unavailable() {
            return new PlanStats(0, 0, List.of(), false);
        }
    }

    public record RecentPlan(String id, String planNo, String origin, String destination,
                             OffsetDateTime etdUtc, String status, OffsetDateTime createdAt) {
    }

    private record Envelope<T>(String code, String message, T data, String traceId) {
    }

    private record StatsDto(CountsDto counts, List<RecentPlanDto> recentPlans) {
    }

    private record CountsDto(Integer draft, Integer calculated) {
    }

    private record RecentPlanDto(String id, String planNo, String origin, String destination,
                                 OffsetDateTime etdUtc, String status, OffsetDateTime createdAt) {
    }
}
