package com.aerotally.navdata.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FuelPolicyParams(
        BigDecimal contingencyPct,
        Integer finalReserveMin,
        BigDecimal holdingFlowKgH,
        BigDecimal taxiKg,
        Integer taxiMin,
        Boolean tankeringEnabled) {
}
