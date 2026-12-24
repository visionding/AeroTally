package com.aerotally.aeroinfo.weather;

import com.aerotally.aeroinfo.config.NoaaAwcProperties;
import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * Optional NOAA Aviation Weather Center adapter. Uses the public AWC data API for METAR and TAF.
 * AWC does not expose a global winds-aloft point API, so {@link #wind} delegates to the deterministic
 * mock provider until a real wind/temperature grid provider is added.
 */
@Component
@Primary
@ConditionalOnProperty(prefix = "aerotally.aero-info.weather", name = "provider", havingValue = "noaa-awc")
public class NoaaAwcWeatherProvider implements WeatherProvider {

    public static final String SOURCE = "NOAA_AWC";
    public static final String FALLBACK_SOURCE = "MOCK_FALLBACK";

    private static final Logger log = LoggerFactory.getLogger(NoaaAwcWeatherProvider.class);

    private final NoaaAwcProperties properties;
    private final MockWeatherProvider mockWeatherProvider;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public NoaaAwcWeatherProvider(NoaaAwcProperties properties,
                                  MockWeatherProvider mockWeatherProvider,
                                  ObjectMapper objectMapper) {
        this.properties = properties;
        this.mockWeatherProvider = mockWeatherProvider;
        this.objectMapper = objectMapper;
        this.restClient = buildRestClient(properties);
    }

    @Override
    public WeatherObservation metar(String stationIcao, Instant at) {
        String icao = normalizeStation(stationIcao);
        try {
            String body = fetch("metar", icao);
            WeatherObservation observation = parseMetar(icao, body);
            if (observation != null) {
                return observation;
            }
            return fallbackMetar(icao, at, "empty or malformed response");
        } catch (RestClientException | JsonProcessingException ex) {
            return fallbackMetar(icao, at, describe(ex));
        }
    }

    @Override
    public WeatherObservation taf(String stationIcao, Instant at) {
        String icao = normalizeStation(stationIcao);
        try {
            String body = fetch("taf", icao);
            WeatherObservation observation = parseTaf(icao, body);
            if (observation != null) {
                return observation;
            }
            return fallbackTaf(icao, at, "empty or malformed response");
        } catch (RestClientException | JsonProcessingException ex) {
            return fallbackTaf(icao, at, describe(ex));
        }
    }

    @Override
    public WindObservation wind(String ident, int altitudeFt, Instant at) {
        return mockWeatherProvider.wind(ident, altitudeFt, at);
    }

    @Override
    public String source() {
        return SOURCE;
    }

    private String fetch(String dataset, String icao) {
        return restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/" + dataset)
                        .queryParam("ids", icao)
                        .queryParam("format", "json")
                        .build())
                .retrieve()
                .body(String.class);
    }

    WeatherObservation parseMetar(String icao, String body) throws JsonProcessingException {
        if (body == null || body.isBlank()) {
            return null;
        }
        JsonNode root = objectMapper.readTree(body);
        if (root == null || !root.isArray()) {
            return null;
        }
        JsonNode selected = null;
        Instant selectedTime = null;
        for (JsonNode node : root) {
            if (!node.isObject() || text(node, "rawOb").isBlank()) {
                continue;
            }
            Instant time = firstInstant(node, "obsTime", "reportTime");
            if (selected == null || (time != null && (selectedTime == null || time.isAfter(selectedTime)))) {
                selected = node;
                selectedTime = time;
            }
        }
        if (selected == null || selectedTime == null) {
            return null;
        }
        String raw = text(selected, "rawOb");
        return new WeatherObservation(icao, "METAR", raw, selectedTime, selectedTime,
                selectedTime.plus(1, ChronoUnit.HOURS), SOURCE, false);
    }

    WeatherObservation parseTaf(String icao, String body) throws JsonProcessingException {
        if (body == null || body.isBlank()) {
            return null;
        }
        JsonNode root = objectMapper.readTree(body);
        if (root == null || !root.isArray()) {
            return null;
        }
        JsonNode selected = null;
        Instant selectedTime = null;
        for (JsonNode node : root) {
            if (!node.isObject() || text(node, "rawTAF").isBlank()) {
                continue;
            }
            Instant time = firstInstant(node, null, "issueTime");
            if (time == null) {
                time = epoch(node, "validTimeFrom");
            }
            if (selected == null || (time != null && (selectedTime == null || time.isAfter(selectedTime)))) {
                selected = node;
                selectedTime = time;
            }
        }
        if (selected == null) {
            return null;
        }
        Instant issuedAt = firstInstant(selected, null, "issueTime");
        Instant validFrom = epoch(selected, "validTimeFrom");
        Instant validTo = epoch(selected, "validTimeTo");
        if (issuedAt == null) {
            issuedAt = validFrom;
        }
        if (issuedAt == null) {
            return null;
        }
        if (validFrom == null) {
            validFrom = issuedAt;
        }
        if (validTo == null || !validTo.isAfter(validFrom)) {
            validTo = validFrom.plus(24, ChronoUnit.HOURS);
        }
        return new WeatherObservation(icao, "TAF", text(selected, "rawTAF"), issuedAt, validFrom, validTo, SOURCE, false);
    }

    private WeatherObservation fallbackMetar(String icao, Instant at, String reason) {
        log.warn("NOAA AWC METAR unavailable for {}: {}", icao, reason);
        if (!properties.isFallbackToMock()) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "NOAA AWC 气象源暂不可用");
        }
        WeatherObservation mock = mockWeatherProvider.metar(icao, at);
        return fallbackObservation(mock);
    }

    private WeatherObservation fallbackTaf(String icao, Instant at, String reason) {
        log.warn("NOAA AWC TAF unavailable for {}: {}", icao, reason);
        if (!properties.isFallbackToMock()) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "NOAA AWC 气象源暂不可用");
        }
        WeatherObservation mock = mockWeatherProvider.taf(icao, at);
        return fallbackObservation(mock);
    }

    private static WeatherObservation fallbackObservation(WeatherObservation mock) {
        return new WeatherObservation(mock.stationIcao(), mock.kind(), mock.raw(), mock.issuedAt(),
                mock.validFrom(), mock.validTo(), FALLBACK_SOURCE, true);
    }

    private static String normalizeStation(String stationIcao) {
        String icao = stationIcao == null ? "" : stationIcao.trim().toUpperCase(Locale.ROOT);
        if (!icao.matches("^[A-Z]{4}$")) {
            throw ApiException.validation("icao", "机场必须为 4 位大写 ICAO 代码");
        }
        return icao;
    }

    private static Instant firstInstant(JsonNode node, String epochField, String isoTimestampField) {
        Instant fromEpoch = epoch(node, epochField);
        return fromEpoch != null ? fromEpoch : isoTimestamp(node, isoTimestampField);
    }

    private static Instant epoch(JsonNode node, String field) {
        if (field == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || !value.isNumber() || value.asLong() <= 0) {
            return null;
        }
        return Instant.ofEpochSecond(value.asLong());
    }

    private static Instant isoTimestamp(JsonNode node, String field) {
        String value = text(node, field);
        if (value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(value).toInstant();
            } catch (DateTimeParseException ex) {
                return null;
            }
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.asText().trim() : "";
    }

    private static String describe(Exception ex) {
        if (ex instanceof RestClientResponseException responseException) {
            return "HTTP " + responseException.getStatusCode().value();
        }
        return ex.getClass().getSimpleName();
    }

    private static RestClient buildRestClient(NoaaAwcProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(nonNegative(properties.getConnectTimeout(), Duration.ofSeconds(2)))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(nonNegative(properties.getReadTimeout(), Duration.ofSeconds(5)));
        return RestClient.builder()
                .baseUrl(stripTrailingSlash(properties.getBaseUrl()))
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.USER_AGENT, properties.getUserAgent() == null
                        ? "AeroTally-AeroInfo/0.1" : properties.getUserAgent())
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    private static Duration nonNegative(Duration value, Duration fallback) {
        return value == null || value.isNegative() || value.isZero() ? fallback : value;
    }

    private static String stripTrailingSlash(String value) {
        if (value == null || value.isBlank()) {
            return "https://aviationweather.gov/api/data";
        }
        String trimmed = value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
