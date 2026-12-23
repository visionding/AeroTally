package com.aerotally.flightplan.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class AeroInfoClient {

    private final RestClient restClient;

    public AeroInfoClient(@Qualifier("aeroInfoRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    public AeroBriefingDto fetchBriefing(List<String> stations,
                                         List<Map<String, Object>> points,
                                         int altitudeFt,
                                         OffsetDateTime etdUtc) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("stations", stations);
        body.put("points", points);
        body.put("altitudeFt", altitudeFt);
        if (etdUtc != null) {
            body.put("etdUtc", etdUtc.toString());
        }
        Envelope<AeroBriefingDto> response = restClient.post()
                .uri("/internal/v1/aero-briefing")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });
        return response == null ? null : response.data();
    }

    private record Envelope<T>(String code, String message, T data, String traceId) {
    }

    public record AeroBriefingDto(
            OffsetDateTime generatedAt,
            String source,
            boolean stale,
            List<WindDto> winds,
            List<StationWeatherDto> stationWeather,
            List<NotamDto> notams) {
    }

    public record WindDto(String ident, int altitudeFt, int windDirDeg, int windKt, BigDecimal tempC) {
    }

    public record StationWeatherDto(
            String stationIcao,
            String kind,
            String raw,
            OffsetDateTime issuedAt,
            OffsetDateTime validFrom,
            OffsetDateTime validTo,
            String source,
            boolean stale) {
    }

    public record NotamDto(
            String id,
            String airportIcao,
            String fir,
            String classification,
            OffsetDateTime validFrom,
            OffsetDateTime validTo,
            String text,
            String source,
            boolean stale) {
    }
}
