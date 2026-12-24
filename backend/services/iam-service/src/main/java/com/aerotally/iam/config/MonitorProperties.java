package com.aerotally.iam.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Monitor BFF settings: probe timeout for upstream clients/health checks and the five service targets.
 */
@ConfigurationProperties(prefix = "aerotally.monitor")
public class MonitorProperties {

    private Duration timeout = Duration.ofMillis(500);
    private List<ServiceTarget> services = new ArrayList<>();

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public List<ServiceTarget> getServices() {
        return services;
    }

    public void setServices(List<ServiceTarget> services) {
        this.services = services;
    }

    public static class ServiceTarget {
        private String name;
        private String baseUrl;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }
    }
}
