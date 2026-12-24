package com.aerotally.aeroinfo.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.Set;

/**
 * Binds optional external provider settings and rejects unknown provider selections at startup.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({NoaaAwcProperties.class, FaaNotamProperties.class})
public class AeroInfoConfig {

    private static final Set<String> WEATHER_PROVIDERS = Set.of("mock", "noaa-awc");
    private static final Set<String> NOTAM_PROVIDERS = Set.of("mock", "faa");

    public AeroInfoConfig(@Value("${aerotally.aero-info.weather.provider:mock}") String weatherProvider,
                          @Value("${aerotally.aero-info.notam.provider:mock}") String notamProvider) {
        if (!WEATHER_PROVIDERS.contains(weatherProvider)) {
            throw new IllegalStateException("Unsupported aerotally.aero-info.weather.provider mode: " + weatherProvider);
        }
        if (!NOTAM_PROVIDERS.contains(notamProvider)) {
            throw new IllegalStateException("Unsupported aerotally.aero-info.notam.provider mode: " + notamProvider);
        }
    }
}
