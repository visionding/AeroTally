package com.aerotally.aeroinfo;

import com.aerotally.aeroinfo.config.AeroInfoConfig;
import com.aerotally.aeroinfo.notam.FaaNotamProvider;
import com.aerotally.aeroinfo.notam.NotamProvider;
import com.aerotally.aeroinfo.weather.MockSigmetProvider;
import com.aerotally.aeroinfo.weather.NoaaAwcWeatherProvider;
import com.aerotally.aeroinfo.weather.SigmetProvider;
import com.aerotally.aeroinfo.weather.WeatherProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "aerotally.aero-info.weather.provider=noaa-awc",
        "aerotally.aero-info.notam.provider=faa",
        "aerotally.aero-info.faa-notam.client-id=test-client-id",
        "aerotally.aero-info.faa-notam.client-secret=test-client-secret"
})
@ActiveProfiles("memory")
class AeroInfoProviderWiringTest {

    @Autowired
    private WeatherProvider weatherProvider;

    @Autowired
    private NotamProvider notamProvider;

    @Autowired
    private SigmetProvider sigmetProvider;

    @Test
    void optionalRealProvidersReplaceMocksWhenConfigured() {
        assertThat(weatherProvider).isInstanceOf(NoaaAwcWeatherProvider.class);
        assertThat(notamProvider).isInstanceOf(FaaNotamProvider.class);
        assertThat(sigmetProvider).isInstanceOf(MockSigmetProvider.class);
    }

    @Test
    void rejectsUnknownProviderModes() {
        assertThatThrownBy(() -> new AeroInfoConfig("unknown", "mock"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("weather.provider");
        assertThatThrownBy(() -> new AeroInfoConfig("mock", "unknown"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("notam.provider");
    }
}
