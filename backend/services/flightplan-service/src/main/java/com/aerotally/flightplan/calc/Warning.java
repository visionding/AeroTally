package com.aerotally.flightplan.calc;

public record Warning(String code, String message, WarningSeverity severity) {

    public static final String DEMO_DATA_NOT_FOR_DISPATCH = "DEMO_DATA_NOT_FOR_DISPATCH";
    public static final String ROUTE_SEGMENT_DIRECT = "ROUTE_SEGMENT_DIRECT";
    public static final String WIND_UNREALISTIC = "WIND_UNREALISTIC";
    public static final String ALTERNATE_NONE = "ALTERNATE_NONE";
    public static final String WEIGHT_LIMIT_EXCEEDED = "WEIGHT_LIMIT_EXCEEDED";
    public static final String WEATHER_STALE = "WEATHER_STALE";
    public static final String NOTAM_UNAVAILABLE = "NOTAM_UNAVAILABLE";
    public static final String ETOPS_LIMIT_EXCEEDED = "ETOPS_LIMIT_EXCEEDED";

    public static Warning demo() {
        return new Warning(DEMO_DATA_NOT_FOR_DISPATCH, "演示计算结果，非签派放行依据", WarningSeverity.INFO);
    }
}
