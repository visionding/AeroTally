package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;

/**
 * Validates webhook destinations to reduce SSRF exposure: only public http(s) hosts are allowed,
 * credentials and internal/loopback/link-local addresses are rejected.
 */
public final class WebhookUrlValidator {

    private WebhookUrlValidator() {
    }

    public static String validate(String rawUrl, String field) {
        String url = rawUrl == null ? "" : rawUrl.trim();
        if (url.isEmpty() || url.length() > 500) {
            throw invalid(field, "Webhook URL 必填且不超过 500 个字符");
        }
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException ex) {
            throw invalid(field, "Webhook URL 格式无效");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw invalid(field, "Webhook URL 仅支持 http 或 https");
        }
        if (uri.getUserInfo() != null && !uri.getUserInfo().isBlank()) {
            throw invalid(field, "Webhook URL 不允许包含用户信息");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw invalid(field, "Webhook URL 缺少主机名");
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        if (normalizedHost.equals("localhost") || normalizedHost.endsWith(".localhost")
                || normalizedHost.endsWith(".local") || normalizedHost.endsWith(".internal")) {
            throw invalid(field, "Webhook URL 不允许指向内网或本机地址");
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) {
                throw invalid(field, "Webhook 主机无法解析");
            }
            for (InetAddress address : addresses) {
                if (isBlockedAddress(address)) {
                    throw invalid(field, "Webhook URL 不允许指向内网或本机地址");
                }
            }
        } catch (UnknownHostException ex) {
            throw invalid(field, "Webhook 主机无法解析");
        }
        return uri.toString();
    }

    public static boolean isAllowedForDelivery(String url) {
        try {
            validate(url, "url");
            return true;
        } catch (ApiException ex) {
            return false;
        }
    }

    private static boolean isBlockedAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            // 100.64.0.0/10 carrier-grade NAT, 0.0.0.0/8
            return first == 0 || (first == 100 && second >= 64 && second <= 127);
        }
        // IPv6 unique local (fc00::/7) and IPv4-mapped private addresses handled by InetAddress checks above.
        int first = bytes[0] & 0xff;
        return (first & 0xfe) == 0xfc;
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败", List.of(new FieldIssue(field, message)));
    }
}
