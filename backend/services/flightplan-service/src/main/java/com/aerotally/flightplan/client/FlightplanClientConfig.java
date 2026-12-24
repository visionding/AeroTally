package com.aerotally.flightplan.client;

import com.aerotally.common.core.trace.TraceContext;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Configuration(proxyBeanMethods = false)
public class FlightplanClientConfig {

    @Bean
    public RestClient navdataRestClient(RestClient.Builder builder,
                                        @Value("${aerotally.clients.navdata-base-url}") String baseUrl,
                                        @Value("${aerotally.clients.connect-timeout-ms:2000}") int connectTimeoutMs,
                                        @Value("${aerotally.clients.read-timeout-ms:5000}") int readTimeoutMs) {
        return configuredBuilder(builder, baseUrl, connectTimeoutMs, readTimeoutMs).build();
    }

    @Bean
    public RestClient aeroInfoRestClient(RestClient.Builder builder,
                                         @Value("${aerotally.clients.aero-info-base-url}") String baseUrl,
                                         @Value("${aerotally.clients.connect-timeout-ms:2000}") int connectTimeoutMs,
                                         @Value("${aerotally.clients.read-timeout-ms:5000}") int readTimeoutMs) {
        return configuredBuilder(builder, baseUrl, connectTimeoutMs, readTimeoutMs).build();
    }

    @Bean
    public RestClient iamRestClient(RestClient.Builder builder,
                                    @Value("${aerotally.clients.iam-base-url}") String baseUrl,
                                    @Value("${aerotally.clients.connect-timeout-ms:2000}") int connectTimeoutMs,
                                    @Value("${aerotally.clients.read-timeout-ms:5000}") int readTimeoutMs) {
        return configuredBuilder(builder, baseUrl, connectTimeoutMs, readTimeoutMs).build();
    }

    private static RestClient.Builder configuredBuilder(RestClient.Builder builder, String baseUrl,
                                                        int connectTimeoutMs, int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(1, connectTimeoutMs));
        factory.setReadTimeout(Math.max(1, readTimeoutMs));
        return builder.clone().baseUrl(baseUrl).requestFactory(factory)
                .requestInterceptor(tokenForwardingInterceptor());
    }

    private static ClientHttpRequestInterceptor tokenForwardingInterceptor() {
        return (request, body, execution) -> {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                HttpServletRequest incoming = attributes.getRequest();
                String authorization = incoming.getHeader(HttpHeaders.AUTHORIZATION);
                if (authorization != null && !authorization.isBlank()) {
                    request.getHeaders().set(HttpHeaders.AUTHORIZATION, authorization);
                }
            }
            String traceId = MDC.get(TraceContext.MDC_KEY);
            if (traceId != null && !traceId.isBlank()) {
                request.getHeaders().set(TraceContext.HEADER, traceId);
            }
            return execution.execute(request, body);
        };
    }
}
