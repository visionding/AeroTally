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
 * credentials and internal/loopback/link-local/reserved addresses are rejected.
 */
public final class WebhookUrlValidator {

    private WebhookUrlValidator() {
    }

    public static String validate(String rawUrl, String field) {
        return resolve(rawUrl, field).normalizedUrl();
    }

    /**
     * Resolves and validates a webhook URL, returning the exact public addresses that were checked.
     * Transports must connect only to these pinned addresses so a DNS rebind cannot swap in an internal IP.
     */
    public static ResolvedTarget resolve(String rawUrl, String field) {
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
            int port = uri.getPort() > 0 ? uri.getPort() : ("https".equals(scheme) ? 443 : 80);
            return new ResolvedTarget(uri.toString(), normalizedHost, port, List.of(addresses));
        } catch (UnknownHostException ex) {
            throw invalid(field, "Webhook 主机无法解析");
        }
    }

    public record ResolvedTarget(String normalizedUrl, String host, int port, List<InetAddress> addresses) {
        public ResolvedTarget {
            addresses = List.copyOf(addresses);
        }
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
            return isBlockedIpv4(bytes);
        }
        return isBlockedIpv6(bytes);
    }

    private static boolean isBlockedIpv4(byte[] bytes) {
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        int third = bytes[2] & 0xff;
        return first == 0                                  // 0.0.0.0/8
                || first == 10                             // 10.0.0.0/8
                || first == 127                            // 127.0.0.0/8
                || (first == 100 && second >= 64 && second <= 127)   // 100.64.0.0/10 CGNAT
                || (first == 169 && second == 254)         // 169.254.0.0/16 link-local
                || (first == 172 && second >= 16 && second <= 31)    // 172.16.0.0/12
                || (first == 192 && second == 0 && third == 0)       // 192.0.0.0/24
                || (first == 192 && second == 0 && third == 2)       // 192.0.2.0/24 TEST-NET-1
                || (first == 192 && second == 168)         // 192.168.0.0/16
                || (first == 198 && (second == 18 || second == 19))  // 198.18.0.0/15 benchmarking
                || (first == 198 && second == 51 && third == 100)    // 198.51.100.0/24 TEST-NET-2
                || (first == 203 && second == 0 && third == 113)     // 203.0.113.0/24 TEST-NET-3
                || first >= 224;                           // multicast + reserved 224.0.0.0/4, 240.0.0.0/4
    }

    private static boolean isBlockedIpv6(byte[] bytes) {
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        if ((first & 0xfe) == 0xfc) {                  // fc00::/7 unique local
            return true;
        }
        if (first == 0x00 && second == 0x00) {         // ::/96 (unspecified, loopback, IPv4-compatible)
            return true;
        }
        if (first == 0x00 && second == 0x64 && (bytes[2] & 0xff) == 0xff && (bytes[3] & 0xff) == 0x9b) {
            return true;                               // 64:ff9b::/96 NAT64
        }
        if (first == 0x01 && second == 0x00 && bytes[2] == 0 && bytes[3] == 0) {
            return true;                               // 100::/64 discard-only
        }
        if (first == 0x20 && second == 0x01) {
            int third = bytes[2] & 0xff;
            int fourth = bytes[3] & 0xff;
            if ((third == 0x0d && fourth == 0xb8)       // 2001:db8::/32 documentation
                    || (third & 0xfe) == 0x00           // 2001::/32 Teredo
                    || (third == 0x00)) {               // 2001:0::/32
                return true;
            }
            if (third == 0x00 && (fourth & 0xf0) == 0x00) {
                return true;
            }
            if ((third == 0x00 && (fourth == 0x10 || fourth == 0x20))) {
                return true;                           // 2001:10::/28, 2001:20::/28
            }
        }
        if (first == 0x20 && second == 0x02) {
            return true;                               // 2002::/16 6to4
        }
        if (first == 0x3f && second == 0xff && (bytes[2] & 0xff) == 0xf0) {
            return true;                               // 3fff::/20 documentation
        }
        if (first == 0xff) {                           // multicast
            return true;
        }
        return false;
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败", List.of(new FieldIssue(field, message)));
    }
}
