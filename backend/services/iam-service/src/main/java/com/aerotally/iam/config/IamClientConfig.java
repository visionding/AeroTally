package com.aerotally.iam.config;

import com.aerotally.common.core.trace.TraceContext;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MonitorProperties.class)
public class IamClientConfig {

    @Bean
    public RestClient flightplanRestClient(RestClient.Builder builder,
                                           MonitorProperties monitorProperties,
                                           @Value("${aerotally.clients.flightplan-base-url}") String baseUrl) {
        return buildClient(builder, baseUrl, monitorProperties);
    }

    @Bean
    public RestClient navdataRestClient(RestClient.Builder builder,
                                        MonitorProperties monitorProperties,
                                        @Value("${aerotally.clients.navdata-base-url:http://localhost:8082}") String baseUrl) {
        return buildClient(builder, baseUrl, monitorProperties);
    }

    @Bean
    public RestClient aeroInfoRestClient(RestClient.Builder builder,
                                         MonitorProperties monitorProperties,
                                         @Value("${aerotally.clients.aero-info-base-url:http://localhost:8083}") String baseUrl) {
        return buildClient(builder, baseUrl, monitorProperties);
    }

    private static RestClient buildClient(RestClient.Builder builder, String baseUrl,
                                          MonitorProperties monitorProperties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        int timeoutMs = (int) Math.max(100L, monitorProperties.getTimeout().toMillis());
        requestFactory.setConnectTimeout(timeoutMs);
        requestFactory.setReadTimeout(timeoutMs);
        return builder.clone()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .requestInterceptor(tokenForwardingInterceptor())
                .build();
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
