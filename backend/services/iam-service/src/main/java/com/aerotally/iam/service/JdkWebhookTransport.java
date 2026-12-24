package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.util.Timeout;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/**
 * Outbound webhook sender hardened against SSRF/DNS rebinding: each destination is resolved and
 * validated at send time, then the HTTP connection is pinned to those exact public addresses.
 * Redirects and automatic retries are disabled and timeouts are short.
 */
@Component
public class JdkWebhookTransport implements WebhookTransport {

    private static final Timeout CONNECT_TIMEOUT = Timeout.ofSeconds(2);
    private static final Timeout RESPONSE_TIMEOUT = Timeout.ofSeconds(4);

    @Override
    public int post(String url, String body, Map<String, String> headers) {
        WebhookUrlValidator.ResolvedTarget target;
        try {
            target = WebhookUrlValidator.resolve(url, "url");
        } catch (ApiException ex) {
            throw new IllegalArgumentException("Webhook destination is not allowed", ex);
        }

        PoolingHttpClientConnectionManager connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(pinnedResolver(target))
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(CONNECT_TIMEOUT)
                        .setSocketTimeout(RESPONSE_TIMEOUT)
                        .build())
                .setMaxConnTotal(1)
                .setMaxConnPerRoute(1)
                .build();
        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(CONNECT_TIMEOUT)
                .setResponseTimeout(RESPONSE_TIMEOUT)
                .build();

        try (CloseableHttpClient client = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .setDefaultRequestConfig(requestConfig)
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .build()) {
            HttpPost request = new HttpPost(target.normalizedUrl());
            request.setHeader("Content-Type", "application/json");
            request.setHeader("User-Agent", "AeroTally-Webhook/1.0");
            headers.forEach(request::setHeader);
            request.setEntity(new StringEntity(body, ContentType.APPLICATION_JSON.withCharset(StandardCharsets.UTF_8)));
            return client.execute(request, response -> {
                EntityUtils.consumeQuietly(response.getEntity());
                return response.getCode();
            });
        } catch (Exception ex) {
            throw new IllegalStateException("Webhook delivery failed: " + ex.getMessage(), ex);
        }
    }

    static DnsResolver pinnedResolver(WebhookUrlValidator.ResolvedTarget target) {
        return new DnsResolver() {
            @Override
            public InetAddress[] resolve(String host) throws UnknownHostException {
                if (host == null || !normalizeHost(host).equals(target.host())) {
                    throw new UnknownHostException(host);
                }
                return target.addresses().toArray(new InetAddress[0]);
            }

            @Override
            public String resolveCanonicalHostname(String host) throws UnknownHostException {
                if (host == null || !normalizeHost(host).equals(target.host())) {
                    throw new UnknownHostException(host);
                }
                return target.host();
            }
        };
    }

    private static String normalizeHost(String host) {
        String normalized = host.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        return normalized;
    }
}
