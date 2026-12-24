package com.aerotally.aeroinfo.weather;

import com.aerotally.aeroinfo.config.NoaaAwcProperties;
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
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NoaaAwcWeatherProviderTest {

    private static final Instant AT = Instant.parse("2026-12-24T04:00:00Z");

    private HttpServer server;
    private final AtomicReference<String> metarBody = new AtomicReference<>("[]");
    private final AtomicReference<String> tafBody = new AtomicReference<>("[]");
    private final AtomicInteger metarStatus = new AtomicInteger(200);
    private final AtomicInteger tafStatus = new AtomicInteger(200);
    private final AtomicReference<String> lastQuery = new AtomicReference<>("");
    private final AtomicReference<String> lastPath = new AtomicReference<>("");
    private final AtomicReference<String> lastUserAgent = new AtomicReference<>("");

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/data", this::handle);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void mapsAwcMetarAndTafIntoNormalizedObservations() {
        metarBody.set("""
                [
                  {
                    "icaoId": "KJFK",
                    "obsTime": 1798084260,
                    "reportTime": "2026-12-24T04:00:00.000Z",
                    "metarType": "METAR",
                    "rawOb": "METAR KJFK 240351Z 13021G28KT 10SM BKN070 15/13 A3009"
                  }
                ]
                """);
        Instant validFrom = Instant.parse("2026-12-24T00:00:00Z");
        Instant validTo = Instant.parse("2026-12-25T06:00:00Z");
        tafBody.set("""
                [
                  {
                    "icaoId": "KJFK",
                    "issueTime": "2026-12-24T03:30:00.000Z",
                    "validTimeFrom": %d,
                    "validTimeTo": %d,
                    "rawTAF": "TAF KJFK 240330Z 2400/2506 13015KT P6SM BKN070"
                  }
                ]
                """.formatted(validFrom.getEpochSecond(), validTo.getEpochSecond()));
        NoaaAwcWeatherProvider provider = provider(true);

        WeatherObservation metar = provider.metar("KJFK", AT);
        assertThat(metar.stationIcao()).isEqualTo("KJFK");
        assertThat(metar.kind()).isEqualTo("METAR");
        assertThat(metar.raw()).startsWith("METAR KJFK").contains("13021G28KT");
        assertThat(metar.issuedAt()).isEqualTo(Instant.ofEpochSecond(1798084260L));
        assertThat(metar.validFrom()).isEqualTo(metar.issuedAt());
        assertThat(metar.validTo()).isEqualTo(metar.issuedAt().plusSeconds(3600));
        assertThat(metar.source()).isEqualTo(NoaaAwcWeatherProvider.SOURCE);
        assertThat(metar.stale()).isFalse();
        assertThat(lastPath.get()).isEqualTo("/api/data/metar");
        assertThat(lastQuery.get()).isEqualTo("ids=KJFK&format=json");
        assertThat(lastUserAgent.get()).isEqualTo("test-agent/1.0");

        WeatherObservation taf = provider.taf("KJFK", AT);
        assertThat(taf.stationIcao()).isEqualTo("KJFK");
        assertThat(taf.kind()).isEqualTo("TAF");
        assertThat(taf.raw()).startsWith("TAF KJFK").contains("2400/2506");
        assertThat(taf.issuedAt()).isEqualTo(Instant.parse("2026-12-24T03:30:00Z"));
        assertThat(taf.validFrom()).isEqualTo(validFrom);
        assertThat(taf.validTo()).isEqualTo(validTo);
        assertThat(taf.source()).isEqualTo(NoaaAwcWeatherProvider.SOURCE);
        assertThat(taf.stale()).isFalse();
        assertThat(lastPath.get()).isEqualTo("/api/data/taf");
        assertThat(lastQuery.get()).isEqualTo("ids=KJFK&format=json");
        assertThat(provider.source()).isEqualTo(NoaaAwcWeatherProvider.SOURCE);
    }

    @Test
    void selectsLatestObservationWhenAwcReturnsSeveralRows() {
        metarBody.set("""
                [
                  {"icaoId":"KJFK","obsTime":1798080000,"rawOb":"METAR KJFK OLD"},
                  {"icaoId":"KJFK","obsTime":1798084260,"rawOb":"METAR KJFK NEW"}
                ]
                """);
        NoaaAwcWeatherProvider provider = provider(true);

        WeatherObservation metar = provider.metar("kjfk", AT);

        assertThat(metar.raw()).isEqualTo("METAR KJFK NEW");
        assertThat(metar.stationIcao()).isEqualTo("KJFK");
    }

    @Test
    void emptyResponseOrHttpFailureFallsBackToMockMarkedStale() {
        NoaaAwcWeatherProvider provider = provider(true);

        WeatherObservation emptyFallback = provider.metar("ZSPD", AT);
        assertThat(emptyFallback.source()).isEqualTo(NoaaAwcWeatherProvider.FALLBACK_SOURCE);
        assertThat(emptyFallback.stale()).isTrue();
        assertThat(emptyFallback.raw()).contains("(DEMO)");

        tafStatus.set(503);
        tafBody.set("{\"error\":\"unavailable\"}");
        WeatherObservation failureFallback = provider.taf("ZSPD", AT);
        assertThat(failureFallback.source()).isEqualTo(NoaaAwcWeatherProvider.FALLBACK_SOURCE);
        assertThat(failureFallback.stale()).isTrue();
        assertThat(failureFallback.kind()).isEqualTo("TAF");
    }

    @Test
    void throwsServiceUnavailableWhenFallbackIsDisabled() {
        metarStatus.set(500);
        NoaaAwcWeatherProvider provider = provider(false);

        assertThatThrownBy(() -> provider.metar("ZSPD", AT))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).errorCode())
                        .isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test
    void windDelegatesToDeterministicMock() {
        NoaaAwcWeatherProvider provider = provider(true);
        WindObservation expected = new MockWeatherProvider().wind("PUD", 33000, AT);

        assertThat(provider.wind("pud", 33000, AT)).isEqualTo(expected);
    }

    @Test
    void rejectsInvalidStationCode() {
        NoaaAwcWeatherProvider provider = provider(true);

        assertThatThrownBy(() -> provider.metar("ZZ", AT))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    }

    private NoaaAwcWeatherProvider provider(boolean fallbackToMock) {
        NoaaAwcProperties properties = new NoaaAwcProperties();
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/api/data/");
        properties.setConnectTimeout(Duration.ofSeconds(1));
        properties.setReadTimeout(Duration.ofSeconds(2));
        properties.setUserAgent("test-agent/1.0");
        properties.setFallbackToMock(fallbackToMock);
        return new NoaaAwcWeatherProvider(properties, new MockWeatherProvider(), new ObjectMapper());
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        lastPath.set(path);
        lastQuery.set(exchange.getRequestURI().getRawQuery() == null ? "" : exchange.getRequestURI().getRawQuery());
        lastUserAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
        String body;
        int status = 200;
        if (path.endsWith("/metar")) {
            status = metarStatus.get();
            body = metarBody.get();
        } else if (path.endsWith("/taf")) {
            status = tafStatus.get();
            body = tafBody.get();
        } else {
            status = 404;
            body = "{}";
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
