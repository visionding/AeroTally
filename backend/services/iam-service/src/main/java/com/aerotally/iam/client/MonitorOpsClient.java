package com.aerotally.iam.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Aggregates internal ops endpoints from flightplan, navdata and aero-info for the monitor BFF.
 * Every call degrades to an unavailable block instead of failing the whole dashboard.
 */
@Component
public class MonitorOpsClient {

    private static final Logger log = LoggerFactory.getLogger(MonitorOpsClient.class);

    private final RestClient flightplanRestClient;
    private final RestClient navdataRestClient;
    private final RestClient aeroInfoRestClient;

    public MonitorOpsClient(@Qualifier("flightplanRestClient") RestClient flightplanRestClient,
                            @Qualifier("navdataRestClient") RestClient navdataRestClient,
                            @Qualifier("aeroInfoRestClient") RestClient aeroInfoRestClient) {
        this.flightplanRestClient = flightplanRestClient;
        this.navdataRestClient = navdataRestClient;
        this.aeroInfoRestClient = aeroInfoRestClient;
    }

    public CalcStatsData fetchCalcStats(OffsetDateTime from, OffsetDateTime to) {
        try {
            Envelope<CalcStatsDto> response = flightplanRestClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/internal/v1/ops/calc-stats")
                            .queryParam("from", from.toInstant().toString())
                            .queryParam("to", to.toInstant().toString())
                            .build())
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            CalcStatsDto data = response == null ? null : response.data();
            if (data == null) {
                return CalcStatsData.unavailable(from, to);
            }
            List<CalcFailureData> failures = data.failures() == null ? List.of() : data.failures().stream()
                    .map(item -> new CalcFailureData(item.planId(), item.planNo(), item.errorCode(),
                            item.message(), item.traceId(), item.occurredAt()))
                    .toList();
            return new CalcStatsData(
                    data.from() == null ? from : data.from(),
                    data.to() == null ? to : data.to(),
                    intValue(data.queued()),
                    intValue(data.running()),
                    intValue(data.succeeded()),
                    intValue(data.failed()),
                    data.failureRate() == null ? 0.0 : data.failureRate(),
                    intValue(data.p95DurationMs()),
                    failures,
                    true);
        } catch (RestClientException ex) {
            log.warn("Failed to fetch flightplan calc-stats: {}", ex.getMessage());
            return CalcStatsData.unavailable(from, to);
        }
    }

    public SyncRunsData fetchSyncRuns(int limit) {
        try {
            Envelope<SyncRunsDto> response = aeroInfoRestClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/internal/v1/ops/sync-runs")
                            .queryParam("limit", limit)
                            .build())
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            SyncRunsDto data = response == null ? null : response.data();
            if (data == null) {
                return SyncRunsData.unavailable();
            }
            List<SyncJobData> items = data.items() == null ? List.of() : data.items().stream()
                    .map(item -> new SyncJobData(item.id(), item.dataset(), item.provider(), item.status(),
                            item.lastSuccessAt(), item.startedAt(), item.finishedAt(), item.durationMs(),
                            intValue(item.fetched()), intValue(item.upserted()), intValue(item.failed())))
                    .toList();
            return new SyncRunsData(items, true);
        } catch (RestClientException ex) {
            log.warn("Failed to fetch aero-info sync-runs: {}", ex.getMessage());
            return SyncRunsData.unavailable();
        }
    }

    public CycleData fetchCycle() {
        try {
            Envelope<CycleDto> response = navdataRestClient.get()
                    .uri("/internal/v1/ops/cycle")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            CycleDto data = response == null ? null : response.data();
            if (data == null || data.counts() == null) {
                return CycleData.unavailable();
            }
            CycleCountsDto counts = data.counts();
            return new CycleData(data.airacCode(), data.effectiveFrom(), data.effectiveTo(), data.status(),
                    data.publishedAt(),
                    new CycleCountsData(intValue(counts.airports()), intValue(counts.runways()),
                            intValue(counts.waypoints()), intValue(counts.airways()),
                            intValue(counts.aircraftTypes()), intValue(counts.fuelPolicies())),
                    true);
        } catch (RestClientException ex) {
            log.warn("Failed to fetch navdata cycle: {}", ex.getMessage());
            return CycleData.unavailable();
        }
    }

    private static int intValue(Integer value) {
        return value == null ? 0 : value;
    }

    public record CalcFailureData(String planId, String planNo, String errorCode, String message,
                                  String traceId, OffsetDateTime occurredAt) {
    }

    public record CalcStatsData(OffsetDateTime from, OffsetDateTime to, int queued, int running,
                                int succeeded, int failed, double failureRate, int p95DurationMs,
                                List<CalcFailureData> failures, boolean available) {
        public static CalcStatsData unavailable(OffsetDateTime from, OffsetDateTime to) {
            return new CalcStatsData(from, to, 0, 0, 0, 0, 0.0, 0, List.of(), false);
        }
    }

    public record SyncJobData(String id, String dataset, String provider, String status,
                              OffsetDateTime lastSuccessAt, OffsetDateTime startedAt, OffsetDateTime finishedAt,
                              Integer durationMs, int fetched, int upserted, int failed) {
    }

    public record SyncRunsData(List<SyncJobData> items, boolean available) {
        public static SyncRunsData unavailable() {
            return new SyncRunsData(List.of(), false);
        }
    }

    public record CycleCountsData(int airports, int runways, int waypoints, int airways,
                                  int aircraftTypes, int fuelPolicies) {
    }

    public record CycleData(String airacCode, OffsetDateTime effectiveFrom, OffsetDateTime effectiveTo,
                            String status, OffsetDateTime publishedAt, CycleCountsData counts, boolean available) {
        public static CycleData unavailable() {
            return new CycleData(null, null, null, null, null, null, false);
        }
    }

    private record Envelope<T>(String code, String message, T data, String traceId) {
    }

    private record CalcFailureDto(String planId, String planNo, String errorCode, String message,
                                  String traceId, OffsetDateTime occurredAt) {
    }

    private record CalcStatsDto(OffsetDateTime from, OffsetDateTime to, Integer queued, Integer running,
                                Integer succeeded, Integer failed, Double failureRate, Integer p95DurationMs,
                                List<CalcFailureDto> failures) {
    }

    private record SyncRunDto(String id, String dataset, String provider, String status,
                              OffsetDateTime lastSuccessAt, OffsetDateTime startedAt, OffsetDateTime finishedAt,
                              Integer durationMs, Integer fetched, Integer upserted, Integer failed) {
    }

    private record SyncRunsDto(List<SyncRunDto> items, OffsetDateTime generatedAt) {
    }

    private record CycleCountsDto(Integer airports, Integer runways, Integer waypoints, Integer airways,
                                  Integer aircraftTypes, Integer fuelPolicies) {
    }

    private record CycleDto(String airacCode, OffsetDateTime effectiveFrom, OffsetDateTime effectiveTo,
                            String status, OffsetDateTime publishedAt, CycleCountsDto counts,
                            OffsetDateTime generatedAt) {
    }
}
