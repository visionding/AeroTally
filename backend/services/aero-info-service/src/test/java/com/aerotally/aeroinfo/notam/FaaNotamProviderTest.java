package com.aerotally.aeroinfo.notam;

import com.aerotally.aeroinfo.config.FaaNotamProperties;
import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FaaNotamProviderTest {

    private static final Instant FROM = Instant.parse("2026-12-24T04:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-24T10:00:00Z");

    private HttpServer server;
    private final Map<String, String> pageBodies = new LinkedHashMap<>();
    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicReference<String> lastClientId = new AtomicReference<>();
    private final AtomicReference<String> lastClientSecret = new AtomicReference<>();
    private final AtomicReference<String> lastQuery = new AtomicReference<>();
    private final List<String> queries = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/notamapi/v1", this::handle);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void mapsFaaGeoJsonToNormalizedNotamsAndFiltersByWindow() {
        pageBodies.put("1", """
                {
                  "pageSize": 50, "pageNum": 1, "totalCount": 2, "totalPages": 1,
                  "items": [
                    {
                      "type": "Feature",
                      "properties": {
                        "coreNOTAMData": {
                          "notam": {
                            "id": "2026-AWA-1001",
                            "series": "A",
                            "number": "1234/26",
                            "issued": "2026-12-24T03:00:00.000Z",
                            "affectedFIR": "KZNY",
                            "icaoLocation": "KJFK",
                            "effectiveStart": "2026-12-24T00:00:00.000Z",
                            "effectiveEnd": "2026-12-24T12:00:00.000Z",
                            "classification": "DOMESTIC",
                            "text": "RWY 04L CLSD"
                          }
                        }
                      }
                    },
                    {
                      "type": "Feature",
                      "properties": {
                        "coreNOTAMData": {
                          "notam": {
                            "id": "2026-AWA-1002",
                            "affectedFIR": "KZNY",
                            "icaoLocation": "KJFK",
                            "effectiveStart": "2026-12-26T00:00:00.000Z",
                            "effectiveEnd": "2026-12-26T12:00:00.000Z",
                            "text": "OUTSIDE WINDOW"
                          }
                        }
                      }
                    }
                  ]
                }
                """);
        FaaNotamProvider provider = provider("client-id", "client-secret", true, 3);

        List<NotamRecord> records = provider.forStations(List.of("kjfk"), FROM, TO);

        assertThat(records).hasSize(1);
        NotamRecord record = records.get(0);
        assertThat(record.id()).isEqualTo("2026-AWA-1001");
        assertThat(record.airportIcao()).isEqualTo("KJFK");
        assertThat(record.fir()).isEqualTo("KZNY");
        assertThat(record.classification()).isEqualTo("DOMESTIC");
        assertThat(record.validFrom()).isEqualTo(Instant.parse("2026-12-24T00:00:00Z"));
        assertThat(record.validTo()).isEqualTo(Instant.parse("2026-12-24T12:00:00Z"));
        assertThat(record.text()).isEqualTo("RWY 04L CLSD");
        assertThat(record.source()).isEqualTo(FaaNotamProvider.SOURCE);
        assertThat(record.stale()).isFalse();
        assertThat(provider.source()).isEqualTo(FaaNotamProvider.SOURCE);
        assertThat(lastClientId.get()).isEqualTo("client-id");
        assertThat(lastClientSecret.get()).isEqualTo("client-secret");
        Map<String, String> query = parseQuery(lastQuery.get());
        assertThat(query).containsEntry("icaoLocation", "KJFK")
                .containsEntry("pageSize", "50")
                .containsEntry("pageNum", "1")
                .containsEntry("responseFormat", "geoJson");
    }

    @Test
    void followsPaginationAndDeduplicatesByNotamId() {
        pageBodies.put("1", """
                {"pageNum":1,"totalPages":2,"items":[%s]}
                """.formatted(feature("A-1", "2026-12-24T05:00:00.000Z", "2026-12-24T06:00:00.000Z", "FIRST")));
        pageBodies.put("2", """
                {"pageNum":2,"totalPages":2,"items":[%s,%s]}
                """.formatted(
                feature("A-2", "2026-12-24T06:00:00.000Z", "2026-12-24T08:00:00.000Z", "SECOND"),
                feature("A-1", "2026-12-24T05:00:00.000Z", "2026-12-24T06:00:00.000Z", "FIRST UPDATED")));
        FaaNotamProvider provider = provider("id", "secret", true, 3);

        List<NotamRecord> records = provider.forStations(List.of("KJFK"), FROM, TO);

        assertThat(records).extracting(NotamRecord::id).containsExactly("A-1", "A-2");
        assertThat(records).extracting(NotamRecord::text).containsExactly("FIRST UPDATED", "SECOND");
        assertThat(queries).hasSize(2);
        assertThat(queries.stream().map(FaaNotamProviderTest::parseQuery)
                .map(query -> query.get("pageNum")).toList()).containsExactly("1", "2");
    }

    @Test
    void emptyResultIsReturnedWithoutFallback() {
        pageBodies.put("1", """
                {"pageNum":1,"totalPages":1,"items":[]}
                """);
        FaaNotamProvider provider = provider("id", "secret", true, 2);

        assertThat(provider.forStations(List.of("KJFK"), FROM, TO)).isEmpty();
    }

    @Test
    void appliesDefensiveDefaultsForMissingOptionalFields() {
        pageBodies.put("1", """
                {"pageNum":1,"totalPages":1,"items":[
                  {
                    "type": "Feature",
                    "properties": {
                      "coreNOTAMData": {
                        "notam": {
                          "series": "A",
                          "number": "77/26",
                          "issued": "2026-12-24T05:00:00Z",
                          "effectiveStart": "2026-12-24T05:00:00Z",
                          "text": "UNL AND ELEVATED"
                        }
                      }
                    }
                  }
                ]}
                """);
        FaaNotamProvider provider = provider("id", "secret", true, 2);

        List<NotamRecord> records = provider.forStations(List.of("KJFK"), FROM, TO);

        assertThat(records).hasSize(1);
        NotamRecord record = records.get(0);
        assertThat(record.id()).isEqualTo("A77/26");
        assertThat(record.airportIcao()).isEqualTo("KJFK");
        assertThat(record.fir()).isEqualTo("UNKNOWN");
        assertThat(record.classification()).isEqualTo("NOTAM");
        assertThat(record.validTo()).isEqualTo(Instant.parse("9999-12-31T23:59:59Z"));
        assertThat(record.text()).isEqualTo("UNL AND ELEVATED");
    }

    @Test
    void httpFailureFallsBackToMockMarkedStale() {
        status.set(500);
        pageBodies.put("1", "{\"error\":\"internal\"}");
        FaaNotamProvider provider = provider("id", "secret", true, 2);

        List<NotamRecord> records = provider.forStations(List.of("KJFK"), FROM, TO);

        assertThat(records).hasSize(1);
        assertThat(records.get(0).id()).isEqualTo("DEMO-KJFK-001");
        assertThat(records.get(0).source()).isEqualTo(FaaNotamProvider.FALLBACK_SOURCE);
        assertThat(records.get(0).stale()).isTrue();
    }

    @Test
    void httpFailureThrowsServiceUnavailableWhenFallbackDisabled() {
        status.set(401);
        FaaNotamProvider provider = provider("id", "secret", false, 2);

        assertThatThrownBy(() -> provider.forStations(List.of("KJFK"), FROM, TO))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).errorCode())
                        .isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test
    void rejectsCleartextNonLoopbackBaseUrl() {
        FaaNotamProperties properties = new FaaNotamProperties();
        properties.setBaseUrl("http://example.com/notamapi/v1");
        properties.setClientId("id");
        properties.setClientSecret("secret");

        assertThatThrownBy(() -> new FaaNotamProvider(properties, new MockNotamProvider(), new ObjectMapper()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("https");
    }

    @Test
    void rejectsMissingCredentialsAtConstruction() {
        FaaNotamProperties properties = new FaaNotamProperties();
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/notamapi/v1");
        properties.setClientId("");
        properties.setClientSecret("");

        assertThatThrownBy(() -> new FaaNotamProvider(properties, new MockNotamProvider(), new ObjectMapper()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FAA_NOTAM_CLIENT_ID");
    }

    private FaaNotamProvider provider(String clientId, String clientSecret, boolean fallbackToMock, int maxPages) {
        FaaNotamProperties properties = new FaaNotamProperties();
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/notamapi/v1/");
        properties.setClientId(clientId);
        properties.setClientSecret(clientSecret);
        properties.setConnectTimeout(Duration.ofSeconds(1));
        properties.setReadTimeout(Duration.ofSeconds(2));
        properties.setPageSize(50);
        properties.setMaxPages(maxPages);
        properties.setFallbackToMock(fallbackToMock);
        return new FaaNotamProvider(properties, new MockNotamProvider(), new ObjectMapper());
    }

    private static String feature(String id, String start, String end, String text) {
        return """
                {
                  "type": "Feature",
                  "properties": {
                    "coreNOTAMData": {
                      "notam": {
                        "id": "%s",
                        "affectedFIR": "KZNY",
                        "icaoLocation": "KJFK",
                        "effectiveStart": "%s",
                        "effectiveEnd": "%s",
                        "classification": "DOMESTIC",
                        "text": "%s"
                      }
                    }
                  }
                }
                """.formatted(id, start, end, text);
    }

    private void handle(HttpExchange exchange) throws IOException {
        lastClientId.set(exchange.getRequestHeaders().getFirst("client_id"));
        lastClientSecret.set(exchange.getRequestHeaders().getFirst("client_secret"));
        String rawQuery = exchange.getRequestURI().getRawQuery() == null ? "" : exchange.getRequestURI().getRawQuery();
        lastQuery.set(rawQuery);
        queries.add(rawQuery);
        int responseStatus = status.get();
        String body;
        if (responseStatus >= 400) {
            body = pageBodies.getOrDefault("1", "{}");
        } else {
            String page = parseQuery(rawQuery).getOrDefault("pageNum", "1");
            body = pageBodies.getOrDefault(page, "{\"pageNum\":1,\"totalPages\":1,\"items\":[]}");
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(responseStatus, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> values = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return values;
        }
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            if (idx <= 0) {
                continue;
            }
            values.put(URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8));
        }
        return values;
    }
}
