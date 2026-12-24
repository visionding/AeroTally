package com.aerotally.iam.config;

import com.aerotally.common.core.trace.TraceContext;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Configuration(proxyBeanMethods = false)
public class IamClientConfig {

    @Bean
    public RestClient flightplanRestClient(RestClient.Builder builder,
                                           @Value("${aerotally.clients.flightplan-base-url}") String baseUrl) {
        return builder.clone().baseUrl(baseUrl).requestInterceptor(tokenForwardingInterceptor()).build();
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
