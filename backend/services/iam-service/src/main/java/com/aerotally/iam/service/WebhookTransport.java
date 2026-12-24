package com.aerotally.iam.service;

import java.util.Map;

/**
 * Outbound HTTP transport for webhook delivery; extracted so tests can verify delivery without network access.
 */
public interface WebhookTransport {

    int post(String url, String body, Map<String, String> headers);
}
