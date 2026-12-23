package com.aerotally.iam.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WebRequestContextTest {

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void ignoresForwardedForFromUntrustedPeer() {
        MockHttpServletRequest request = request("198.51.100.20");
        request.addHeader("X-Forwarded-For", "203.0.113.9");

        assertThat(WebRequestContext.clientIp(List.of("127.0.0.1"))).isEqualTo("198.51.100.20");
    }

    @Test
    void acceptsLastForwardedHopFromTrustedProxy() {
        MockHttpServletRequest request = request("127.0.0.1");
        request.addHeader("X-Forwarded-For", "203.0.113.9, 198.51.100.20");

        assertThat(WebRequestContext.clientIp(List.of("127.0.0.1"))).isEqualTo("198.51.100.20");
    }

    @Test
    void fallsBackToPeerAddressWhenTrustedProxySendsNoForwardedFor() {
        MockHttpServletRequest request = request("127.0.0.1");

        assertThat(WebRequestContext.clientIp(List.of("127.0.0.1"))).isEqualTo("127.0.0.1");
    }

    private MockHttpServletRequest request(String remoteAddress) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remoteAddress);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        return request;
    }
}
