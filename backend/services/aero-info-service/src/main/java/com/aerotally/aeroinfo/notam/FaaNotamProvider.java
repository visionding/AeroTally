package com.aerotally.aeroinfo.notam;

import com.aerotally.aeroinfo.config.FaaNotamProperties;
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

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Optional FAA NOTAM API adapter using the external-api.faa.gov GeoJSON endpoint.
 * Credentials are sent as {@code client_id}/{@code client_secret} headers and are never logged.
 * The legacy FAA external API is configurable because it may migrate to FAA SWIM/NMS endpoints.
 */
@Component
@Primary
@ConditionalOnProperty(prefix = "aerotally.aero-info.notam", name = "provider", havingValue = "faa")
public class FaaNotamProvider implements NotamProvider {

    public static final String SOURCE = "FAA_NOTAM";
    public static final String FALLBACK_SOURCE = "MOCK_FALLBACK";

    private static final Logger log = LoggerFactory.getLogger(FaaNotamProvider.class);
    private static final Instant OPEN_ENDED_VALID_TO = Instant.parse("9999-12-31T23:59:59Z");
    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_PAGES_LIMIT = 10;

    private final FaaNotamProperties properties;
    private final MockNotamProvider mockNotamProvider;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public FaaNotamProvider(FaaNotamProperties properties,
                            MockNotamProvider mockNotamProvider,
                            ObjectMapper objectMapper) {
        this.properties = properties;
        this.mockNotamProvider = mockNotamProvider;
        this.objectMapper = objectMapper;
        requireCredentials(properties);
        this.restClient = buildRestClient(properties);
    }

    @Override
    public List<NotamRecord> forStations(Collection<String> stations, Instant from, Instant to) {
        if (stations == null || stations.isEmpty()) {
            return List.of();
        }
        Map<String, NotamRecord> recordsById = new LinkedHashMap<>();
        for (String station : stations) {
            String icao = normalizeStation(station);
            try {
                fetchStation(icao, from, to).forEach(record -> recordsById.put(record.id(), record));
            } catch (RestClientException | JsonProcessingException | RemoteDataException ex) {
                log.warn("FAA NOTAM unavailable for {}: {}", icao, describe(ex));
                if (!properties.isFallbackToMock()) {
                    throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "FAA NOTAM 数据源暂不可用");
                }
                for (NotamRecord mock : mockNotamProvider.forStations(List.of(icao), from, to)) {
                    recordsById.put(mock.id(), withSource(mock, FALLBACK_SOURCE, true));
                }
            }
        }
        return recordsById.values().stream()
                .sorted(Comparator.comparing(NotamRecord::validFrom).thenComparing(NotamRecord::id))
                .toList();
    }

    @Override
    public String source() {
        return SOURCE;
    }

    private List<NotamRecord> fetchStation(String icao, Instant from, Instant to)
            throws JsonProcessingException, RemoteDataException {
        Map<String, NotamRecord> records = new LinkedHashMap<>();
        int pageSize = pageSize();
        int maxPages = maxPages();
        for (int page = 1; page <= maxPages; page++) {
            int pageNumber = page;
            String body = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/notams")
                            .queryParam("icaoLocation", icao)
                            .queryParam("pageSize", pageSize)
                            .queryParam("pageNum", pageNumber)
                            .queryParam("responseFormat", "geoJson")
                            .build())
                    .retrieve()
                    .body(String.class);
            if (body == null || body.isBlank()) {
                throw new RemoteDataException("empty response");
            }
            JsonNode root = objectMapper.readTree(body);
            if (root == null || !root.isObject()) {
                throw new RemoteDataException("malformed response");
            }
            JsonNode items = root.get("items");
            if (items == null || !items.isArray()) {
                throw new RemoteDataException("missing items");
            }
            for (JsonNode item : items) {
                NotamRecord record = toRecord(item, icao);
                if (record != null && overlaps(record, from, to)) {
                    records.put(record.id(), record);
                }
            }
            if (items.isEmpty()) {
                break;
            }
            int totalPages = root.path("totalPages").asInt(0);
            if (totalPages > 0 && pageNumber >= totalPages) {
                break;
            }
            if (totalPages == 0 && items.size() < pageSize) {
                break;
            }
        }
        return List.copyOf(records.values());
    }

    NotamRecord toRecord(JsonNode item, String stationIcao) {
        if (item == null || !item.isObject()) {
            return null;
        }
        JsonNode core = item.path("properties").path("coreNOTAMData");
        JsonNode notam = core.path("notam");
        if (notam.isArray() && !notam.isEmpty()) {
            notam = notam.get(0);
        }
        if (!notam.isObject()) {
            notam = item.path("properties").path("notam");
        }
        if (!notam.isObject()) {
            return null;
        }
        String id = text(notam, "id");
        if (id.isBlank()) {
            id = (text(notam, "series") + text(notam, "number")).trim();
        }
        if (id.isBlank()) {
            id = text(notam, "notamNumber");
        }
        if (id.isBlank()) {
            return null;
        }
        Instant validFrom = parseInstant(text(notam, "effectiveStart"));
        if (validFrom == null) {
            validFrom = parseInstant(text(notam, "issued"));
        }
        if (validFrom == null) {
            return null;
        }
        Instant validTo = parseInstant(text(notam, "effectiveEnd"));
        if (validTo == null) {
            validTo = OPEN_ENDED_VALID_TO;
        }
        if (validTo.isBefore(validFrom)) {
            validTo = validFrom;
        }
        String airport = normalizeAirport(text(notam, "icaoLocation"));
        if (airport == null) {
            airport = normalizeAirport(text(notam, "location"));
        }
        if (airport == null) {
            airport = stationIcao;
        }
        String fir = text(notam, "affectedFIR");
        if (fir.isBlank()) {
            fir = "UNKNOWN";
        }
        String classification = text(notam, "classification");
        if (classification.isBlank()) {
            classification = "NOTAM";
        }
        String text = text(notam, "text");
        if (text.isBlank()) {
            text = text(notam, "rawText");
        }
        if (text.isBlank()) {
            text = translationText(core);
        }
        if (text.isBlank()) {
            text = "NOTAM " + id;
        }
        return new NotamRecord(id, airport, fir.toUpperCase(Locale.ROOT), classification.toUpperCase(Locale.ROOT),
                validFrom, validTo, text, SOURCE, false);
    }

    private static boolean overlaps(NotamRecord record, Instant from, Instant to) {
        if (from != null && record.validTo().isBefore(from)) {
            return false;
        }
        return to == null || !record.validFrom().isAfter(to);
    }

    private static String translationText(JsonNode core) {
        JsonNode translations = core.path("notamTranslation");
        if (!translations.isArray()) {
            return "";
        }
        for (JsonNode translation : translations) {
            if (!translation.isObject()) {
                continue;
            }
            String value = text(translation, "formattedText");
            if (value.isBlank()) {
                value = text(translation, "simpleText");
            }
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private static NotamRecord withSource(NotamRecord record, String source, boolean stale) {
        return new NotamRecord(record.id(), record.airportIcao(), record.fir(), record.classification(),
                record.validFrom(), record.validTo(), record.text(), source, stale);
    }

    private static String normalizeStation(String station) {
        String icao = station == null ? "" : station.trim().toUpperCase(Locale.ROOT);
        if (!icao.matches("^[A-Z]{4}$")) {
            throw ApiException.validation("airport", "机场必须为 4 位大写 ICAO 代码");
        }
        return icao;
    }

    private static String normalizeAirport(String value) {
        String airport = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        return airport.matches("^[A-Z]{4}$") ? airport : null;
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) {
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
        if (ex instanceof RemoteDataException) {
            return ex.getMessage();
        }
        return ex.getClass().getSimpleName();
    }

    private int pageSize() {
        int configured = properties.getPageSize();
        if (configured <= 0) {
            return MAX_PAGE_SIZE;
        }
        return Math.min(configured, MAX_PAGE_SIZE);
    }

    private int maxPages() {
        int configured = properties.getMaxPages();
        if (configured <= 0) {
            return 2;
        }
        return Math.min(configured, MAX_PAGES_LIMIT);
    }

    private static void requireCredentials(FaaNotamProperties properties) {
        if (properties.getClientId() == null || properties.getClientId().isBlank()
                || properties.getClientSecret() == null || properties.getClientSecret().isBlank()) {
            throw new IllegalStateException("FAA NOTAM provider requires FAA_NOTAM_CLIENT_ID and FAA_NOTAM_CLIENT_SECRET");
        }
    }

    private static RestClient buildRestClient(FaaNotamProperties properties) {
        String baseUrl = stripTrailingSlash(properties.getBaseUrl());
        URI uri;
        try {
            uri = URI.create(baseUrl);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("Invalid FAA NOTAM base URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"https".equals(scheme) && !("http".equals(scheme) && isLoopbackHost(uri.getHost()))) {
            throw new IllegalStateException("FAA NOTAM base URL must use https (http is allowed only for loopback tests)");
        }
        if (uri.getUserInfo() != null && !uri.getUserInfo().isBlank()) {
            throw new IllegalStateException("FAA NOTAM base URL must not contain user info");
        }
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(nonNegative(properties.getConnectTimeout(), Duration.ofSeconds(2)))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(nonNegative(properties.getReadTimeout(), Duration.ofSeconds(6)));
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultHeader("client_id", properties.getClientId().trim())
                .defaultHeader("client_secret", properties.getClientSecret().trim())
                .defaultHeader(HttpHeaders.USER_AGENT, "AeroTally-AeroInfo/0.1")
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    private static boolean isLoopbackHost(String host) {
        if (host == null) {
            return false;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        return "localhost".equals(normalized) || "127.0.0.1".equals(normalized)
                || "0:0:0:0:0:0:0:1".equals(normalized) || "::1".equals(normalized);
    }

    private static Duration nonNegative(Duration value, Duration fallback) {
        return value == null || value.isNegative() || value.isZero() ? fallback : value;
    }

    private static String stripTrailingSlash(String value) {
        if (value == null || value.isBlank()) {
            return "https://external-api.faa.gov/notamapi/v1";
        }
        String trimmed = value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static final class RemoteDataException extends RuntimeException {
        private RemoteDataException(String message) {
            super(message);
        }
    }
}
