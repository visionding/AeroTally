package com.aerotally.flightplan.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.GlobalExceptionHandler;
import com.aerotally.flightplan.calc.AircraftType;
import com.aerotally.flightplan.calc.Airport;
import com.aerotally.flightplan.calc.Airway;
import com.aerotally.flightplan.calc.AirwaySegment;
import com.aerotally.flightplan.calc.Coordinates;
import com.aerotally.flightplan.calc.FuelPolicy;
import com.aerotally.flightplan.calc.RoutePoint;
import com.aerotally.flightplan.calc.Runway;
import com.aerotally.flightplan.client.AeroInfoClient;
import com.aerotally.flightplan.client.NavdataClient;
import com.aerotally.flightplan.domain.mapper.AircraftRegistrationMapper;
import com.aerotally.flightplan.generated.model.FlightPlanInput;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CalculationServiceTest {

    private final NavdataClient navdataClient = mock(NavdataClient.class);
    private final AeroInfoClient aeroInfoClient = mock(AeroInfoClient.class);
    private final AircraftRegistrationMapper registrationMapper = mock(AircraftRegistrationMapper.class);
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final ExecutorService pool = Executors.newFixedThreadPool(3);

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    private static FlightPlanInput input(long payloadKg) {
        return new FlightPlanInput()
                .origin("ZSPD")
                .destination("ZBAA")
                .etdUtc(OffsetDateTime.now(ZoneOffset.UTC).plusHours(2).withNano(0))
                .routeMode(FlightPlanInput.RouteModeEnum.AIRWAY)
                .routeText("ZSPD A593 PUD ZBAA")
                .aircraftType("A320")
                .payloadKg(payloadKg)
                .costIndex(30)
                .cruiseAltitudeFt(33000)
                .fuelPolicyId("standard-jet")
                .extraFuelKg(0L)
                .alternateRadiusNm(200);
    }

    private CalculationService service(int permits, long waitMs) {
        return service(permits, waitMs, 8000L);
    }

    private CalculationService service(int permits, long waitMs, long singleFlightTimeoutMs) {
        when(aeroInfoClient.fetchBriefing(anyList(), anyList(), anyInt(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(null);
        return new CalculationService(navdataClient, aeroInfoClient, registrationMapper, objectMapper,
                permits, waitMs, singleFlightTimeoutMs);
    }

    @Test
    void concurrentIdenticalCalculationsShareOneInFlightRun() throws Exception {
        CountDownLatch fetchEntered = new CountDownLatch(1);
        CountDownLatch releaseFetch = new CountDownLatch(1);
        when(navdataClient.fetchContext(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenAnswer(invocation -> {
                    fetchEntered.countDown();
                    assertThat(releaseFetch.await(5, TimeUnit.SECONDS)).isTrue();
                    return navdataContext();
                });
        CalculationService calculationService = service(4, 0);
        FlightPlanInput request = input(12000);

        Future<CalculationService.PreparedCalculation> first =
                pool.submit(() -> calculationService.prepare(request, 1L));
        assertThat(fetchEntered.await(5, TimeUnit.SECONDS)).isTrue();
        Future<CalculationService.PreparedCalculation> second =
                pool.submit(() -> calculationService.prepare(request, 1L));
        // Give the second caller time to join the in-flight future before releasing the first.
        Thread.sleep(250);
        releaseFetch.countDown();

        CalculationService.PreparedCalculation one = first.get(5, TimeUnit.SECONDS);
        CalculationService.PreparedCalculation two = second.get(5, TimeUnit.SECONDS);
        assertThat(one).isNotSameAs(two);
        assertThat(one.result()).isNotSameAs(two.result());
        assertThat(one.result().getSummary().getDistanceNm())
                .isEqualByComparingTo(two.result().getSummary().getDistanceNm());
        assertThat(two.result().getMeta().getNavdataCycle()).isEqualTo(one.result().getMeta().getNavdataCycle());
        verify(navdataClient, times(1)).fetchContext(eq("ZSPD"), eq("ZBAA"), eq("A320"),
                eq("standard-jet"), anyList());
    }

    @Test
    void bulkheadRejectsWhenPermitsExhausted() throws Exception {
        CountDownLatch fetchEntered = new CountDownLatch(1);
        CountDownLatch releaseFetch = new CountDownLatch(1);
        when(navdataClient.fetchContext(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenAnswer(invocation -> {
                    fetchEntered.countDown();
                    assertThat(releaseFetch.await(5, TimeUnit.SECONDS)).isTrue();
                    return navdataContext();
                });
        CalculationService calculationService = service(1, 0);

        Future<CalculationService.PreparedCalculation> first =
                pool.submit(() -> calculationService.prepare(input(12000), 1L));
        assertThat(fetchEntered.await(5, TimeUnit.SECONDS)).isTrue();
        try {
            assertThatThrownBy(() -> calculationService.prepare(input(13000), 1L))
                    .isInstanceOfSatisfying(ApiException.class, ex -> {
                        assertThat(ex.errorCode()).isEqualTo(ErrorCode.CALC_BUSY);
                        assertThat(ex.errorCode().status().value()).isEqualTo(429);
                    });
        } finally {
            releaseFetch.countDown();
        }
        assertThat(first.get(5, TimeUnit.SECONDS)).isNotNull();
    }

    @Test
    void failedCalculationClearsInFlightEntryAndAllowsRetry() {
        when(navdataClient.fetchContext(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenThrow(new ApiException(ErrorCode.NAVDATA_UNAVAILABLE, "导航数据服务暂不可用"))
                .thenReturn(navdataContext());
        CalculationService calculationService = service(2, 0);

        assertThatThrownBy(() -> calculationService.prepare(input(12000), 1L))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(ErrorCode.NAVDATA_UNAVAILABLE));
        CalculationService.PreparedCalculation retried = calculationService.prepare(input(12000), 1L);
        assertThat(retried.result().getSummary()).isNotNull();
        verify(navdataClient, times(2)).fetchContext(anyString(), anyString(), anyString(), anyString(), anyList());
    }

    @Test
    void followerWaitIsBoundedAndReturnsCalcBusy() throws Exception {
        CountDownLatch fetchEntered = new CountDownLatch(1);
        CountDownLatch releaseFetch = new CountDownLatch(1);
        when(navdataClient.fetchContext(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenAnswer(invocation -> {
                    fetchEntered.countDown();
                    assertThat(releaseFetch.await(5, TimeUnit.SECONDS)).isTrue();
                    return navdataContext();
                });
        CalculationService calculationService = service(4, 0, 150L);
        FlightPlanInput request = input(12000);

        Future<CalculationService.PreparedCalculation> first =
                pool.submit(() -> calculationService.prepare(request, 1L));
        assertThat(fetchEntered.await(5, TimeUnit.SECONDS)).isTrue();
        try {
            assertThatThrownBy(() -> calculationService.prepare(request, 1L))
                    .isInstanceOfSatisfying(ApiException.class,
                            ex -> assertThat(ex.errorCode()).isEqualTo(ErrorCode.CALC_BUSY));
        } finally {
            releaseFetch.countDown();
        }
        assertThat(first.get(5, TimeUnit.SECONDS)).isNotNull();
    }

    @Test
    void withVersionReturnsIndependentCopy() {
        when(navdataClient.fetchContext(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenReturn(navdataContext());
        CalculationService calculationService = service(2, 0);
        CalculationService.PreparedCalculation prepared = calculationService.prepare(input(12000), 1L);

        var versioned = calculationService.withVersion(prepared.result(), 3);

        assertThat(versioned).isNotSameAs(prepared.result());
        assertThat(versioned.getMeta().getVersion()).isEqualTo(3);
        assertThat(prepared.result().getMeta().getVersion()).isNull();
    }

    @Test
    void calcBusyMapsTo429WithRetryAfterHeader() {
        var response = new GlobalExceptionHandler().handleApiException(
                new ApiException(ErrorCode.CALC_BUSY, "计算服务繁忙，请稍后重试"));

        assertThat(response.getStatusCode().value()).isEqualTo(429);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("2");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("CALC_BUSY");
    }

    private static NavdataClient.NavdataContext navdataContext() {
        Map<String, Airport> airports = new LinkedHashMap<>();
        airports.put("ZSPD", new Airport("ZSPD", "上海浦东国际机场",
                new Coordinates(new BigDecimal("31.1443"), new BigDecimal("121.8083")),
                List.of(new Runway("18L", 3800), new Runway("36R", 3800))));
        airports.put("ZBAA", new Airport("ZBAA", "北京首都国际机场",
                new Coordinates(new BigDecimal("40.0799"), new BigDecimal("116.6031")),
                List.of(new Runway("18L", 3800), new Runway("36R", 3800))));
        airports.put("ZBTJ", new Airport("ZBTJ", "天津滨海国际机场",
                new Coordinates(new BigDecimal("39.1249"), new BigDecimal("117.3462")),
                List.of(new Runway("16R", 3200), new Runway("34L", 3200))));
        Map<String, RoutePoint> points = new LinkedHashMap<>();
        points.put("PUD", new RoutePoint("PUD",
                new Coordinates(new BigDecimal("31.1400"), new BigDecimal("121.8000"))));
        Map<String, Airway> airways = new LinkedHashMap<>();
        airways.put("A593", new Airway("A593", List.of(
                new AirwaySegment("ZSPD", "PUD", new BigDecimal("36.5")),
                new AirwaySegment("PUD", "ZBAA", new BigDecimal("560.0")))));
        AircraftType aircraft = new AircraftType("A320", new BigDecimal("450"), new BigDecimal("2400"),
                78000, 66000, 62500, 42100, 24210, 1800);
        FuelPolicy policy = new FuelPolicy("standard-jet", new BigDecimal("5"), 45,
                new BigDecimal("2400"), new BigDecimal("220"), 15);
        return new NavdataClient.NavdataContext("DEMO-2614", airports, points, airways, aircraft, policy);
    }
}
