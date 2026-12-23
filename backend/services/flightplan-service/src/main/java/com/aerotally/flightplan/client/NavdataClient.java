package com.aerotally.flightplan.client;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.flightplan.calc.AircraftType;
import com.aerotally.flightplan.calc.Airport;
import com.aerotally.flightplan.calc.Airway;
import com.aerotally.flightplan.calc.AirwaySegment;
import com.aerotally.flightplan.calc.Coordinates;
import com.aerotally.flightplan.calc.FuelPolicy;
import com.aerotally.flightplan.calc.RoutePoint;
import com.aerotally.flightplan.calc.Runway;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class NavdataClient {

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public NavdataClient(@Qualifier("navdataRestClient") RestClient restClient, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    public NavdataContext fetchContext(String origin,
                                       String destination,
                                       String aircraftType,
                                       String fuelPolicyId,
                                       List<String> routeTokens) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("origin", origin);
        body.put("destination", destination);
        body.put("aircraftType", aircraftType);
        body.put("fuelPolicyId", fuelPolicyId);
        body.put("routeTokens", routeTokens);
        try {
            Envelope<CalcContextDto> response = restClient.post()
                    .uri("/internal/v1/calc-context")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (response == null || response.data() == null) {
                throw new ApiException(ErrorCode.NAVDATA_UNAVAILABLE, "导航数据响应为空");
            }
            return toDomain(response.data());
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                throw mapNotFound(ex);
            }
            throw new ApiException(ErrorCode.NAVDATA_UNAVAILABLE, "导航数据服务暂不可用");
        } catch (ResourceAccessException ex) {
            throw new ApiException(ErrorCode.NAVDATA_UNAVAILABLE, "导航数据服务暂不可用");
        }
    }

    public void validateAircraftType(String aircraftTypeId) {
        try {
            Envelope<AircraftTypeListDto> response = restClient.get()
                    .uri("/api/v1/aircraft-types")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (response == null || response.data() == null || response.data().items() == null) {
                throw new ApiException(ErrorCode.NAVDATA_UNAVAILABLE, "导航数据响应为空");
            }
            boolean exists = response.data().items().stream()
                    .anyMatch(item -> item != null && item.id() != null
                            && item.id().equalsIgnoreCase(aircraftTypeId));
            if (!exists) {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                        List.of(new FieldIssue("aircraftTypeId", "机型不存在")));
            }
        } catch (RestClientResponseException | ResourceAccessException ex) {
            throw new ApiException(ErrorCode.NAVDATA_UNAVAILABLE, "导航数据服务暂不可用");
        }
    }

    private ApiException mapNotFound(RestClientResponseException ex) {
        String message = "导航数据不存在或未启用";
        try {
            JsonNode node = objectMapper.readTree(ex.getResponseBodyAsString());
            if (node.hasNonNull("message")) {
                message = node.get("message").asText();
            }
        } catch (Exception ignored) {
            // keep default message
        }
        String field = "request";
        if (message.contains("起飞机场")) {
            field = "origin";
        } else if (message.contains("降落机场")) {
            field = "destination";
        } else if (message.contains("机型")) {
            field = "aircraftType";
        } else if (message.contains("燃油政策")) {
            field = "fuelPolicyId";
        }
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }

    private NavdataContext toDomain(CalcContextDto dto) {
        Map<String, Airport> airports = new LinkedHashMap<>();
        for (AirportDto airport : dto.airports() == null ? List.<AirportDto>of() : dto.airports()) {
            airports.put(airport.icao(), new Airport(
                    airport.icao(),
                    airport.name(),
                    new Coordinates(airport.lat(), airport.lon()),
                    airport.runways() == null ? List.of() : airport.runways().stream()
                            .map(runway -> new Runway(runway.designator(), runway.lengthM()))
                            .toList()));
        }
        Map<String, RoutePoint> points = new LinkedHashMap<>();
        for (RoutePointDto point : dto.routePoints() == null ? List.<RoutePointDto>of() : dto.routePoints()) {
            points.put(point.ident(), new RoutePoint(
                    point.ident(),
                    new Coordinates(point.lat(), point.lon())));
        }
        Map<String, Airway> airways = new LinkedHashMap<>();
        for (AirwayDto airway : dto.airways() == null ? List.<AirwayDto>of() : dto.airways()) {
            List<AirwaySegment> segments = airway.segments() == null ? List.of() : airway.segments().stream()
                    .map(segment -> new AirwaySegment(
                            segment.fromIdent(), segment.toIdent(), segment.distanceNm()))
                    .toList();
            airways.put(airway.designator().toUpperCase(Locale.ROOT),
                    new Airway(airway.designator().toUpperCase(Locale.ROOT), segments));
        }
        AircraftTypeDto type = dto.aircraftType();
        FuelPolicyDto policy = dto.fuelPolicy();
        return new NavdataContext(
                dto.navdataCycle() == null ? "UNKNOWN" : dto.navdataCycle(),
                airports,
                points,
                airways,
                new AircraftType(type.icaoCode(), type.tasKt(), type.fuelFlowKgH(),
                        type.dowKg(), type.mzfwKg(), type.mlwKg(), type.mtowKg(), type.maxFuelKg(), type.runwayLenM()),
                new FuelPolicy(policy.id(), policy.contingencyPct(), policy.finalReserveMin(),
                        policy.holdingFlowKgH(), policy.taxiKg(), policy.taxiMin()));
    }

    public record NavdataContext(
            String navdataCycle,
            Map<String, Airport> airports,
            Map<String, RoutePoint> routePoints,
            Map<String, Airway> airways,
            AircraftType aircraftType,
            FuelPolicy fuelPolicy) {
    }

    private record Envelope<T>(String code, String message, T data, String traceId) {
    }

    private record AircraftTypeListDto(List<AircraftTypeRefDto> items) {
    }

    private record AircraftTypeRefDto(String id) {
    }

    private record CalcContextDto(
            String navdataCycle,
            AircraftTypeDto aircraftType,
            FuelPolicyDto fuelPolicy,
            List<AirportDto> airports,
            List<RoutePointDto> routePoints,
            List<AirwayDto> airways) {
    }

    private record AircraftTypeDto(
            String id, String icaoCode, String name, String category,
            BigDecimal tasKt, BigDecimal fuelFlowKgH,
            long mtowKg, long mlwKg, long mzfwKg, long dowKg, long maxFuelKg, int runwayLenM) {
    }

    private record FuelPolicyDto(
            String id, String name, BigDecimal contingencyPct, int finalReserveMin,
            BigDecimal holdingFlowKgH, BigDecimal taxiKg, int taxiMin, boolean tankeringEnabled) {
    }

    private record AirportDto(
            String icao, String name, String city, String country,
            BigDecimal lat, BigDecimal lon, Integer elevationFt, String status, List<RunwayDto> runways) {
    }

    private record RunwayDto(String designator, int lengthM, BigDecimal headingDeg, String surface, boolean ils) {
    }

    private record RoutePointDto(String ident, String type, BigDecimal lat, BigDecimal lon) {
    }

    private record AirwayDto(String designator, String type, Integer lowerFt, Integer upperFt, List<SegmentDto> segments) {
    }

    private record SegmentDto(int seq, String fromIdent, String toIdent, BigDecimal distanceNm, String routeType) {
    }
}
