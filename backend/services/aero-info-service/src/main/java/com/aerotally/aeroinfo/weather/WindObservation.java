package com.aerotally.aeroinfo.weather;

import java.math.BigDecimal;

public record WindObservation(
        String ident,
        int altitudeFt,
        int windDirDeg,
        int windKt,
        BigDecimal tempC) {
}
