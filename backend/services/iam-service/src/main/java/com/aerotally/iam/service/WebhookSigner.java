package com.aerotally.iam.service;

import com.aerotally.iam.domain.entity.WebhookEntity;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Signs outbound webhook deliveries. Only SHA-256(secret) is stored server-side; the HMAC key is the
 * raw 32-byte digest, so receivers derive the same key from the one-time secret without storing plaintext.
 */
public final class WebhookSigner {

    public static final String SIGNATURE_HEADER = "X-AeroTally-Signature";
    public static final String TIMESTAMP_HEADER = "X-AeroTally-Timestamp";
    public static final String EVENT_HEADER = "X-AeroTally-Event";
    public static final String DELIVERY_HEADER = "X-AeroTally-Delivery";

    private WebhookSigner() {
    }

    public static Map<String, String> headers(WebhookEntity webhook,
                                              String event,
                                              String deliveryId,
                                              String body,
                                              long timestampEpochSeconds) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(EVENT_HEADER, event);
        headers.put(DELIVERY_HEADER, deliveryId);
        headers.put(TIMESTAMP_HEADER, String.valueOf(timestampEpochSeconds));
        headers.put(SIGNATURE_HEADER, sign(webhook.getSecretHash(), timestampEpochSeconds, deliveryId, body));
        return headers;
    }

    public static String sign(String secretHash, long timestampEpochSeconds, String deliveryId, String body) {
        Mac mac;
        try {
            mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretKeyBytes(secretHash), "HmacSHA256"));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Unable to initialize webhook signer", ex);
        }
        String payload = timestampEpochSeconds + "." + deliveryId + "." + body;
        byte[] signature = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        return "v1=" + HexFormat.of().formatHex(signature);
    }

    private static byte[] secretKeyBytes(String secretHash) {
        if (secretHash != null && secretHash.length() == 64) {
            try {
                return HexFormat.of().parseHex(secretHash);
            } catch (IllegalArgumentException ignored) {
                // fall through to legacy handling
            }
        }
        return String.valueOf(secretHash).getBytes(StandardCharsets.UTF_8);
    }
}
