package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookUrlValidatorTest {

    @Test
    void rejectsInternalAndReservedAddresses() {
        for (String url : new String[]{
                "http://localhost/hook",
                "http://127.0.0.1/hook",
                "http://10.0.0.5/hook",
                "http://172.16.1.1/hook",
                "http://192.168.1.1/hook",
                "http://169.254.169.254/latest",
                "http://100.64.0.1/hook",
                "http://0.0.0.0/hook",
                "http://224.0.0.1/hook",
                "http://[::1]/hook",
                "http://[fc00::1]/hook",
                "http://[64:ff9b::7f00:1]/hook",
                "http://[2001:db8::1]/hook",
                "http://[2002:7f00:1::]/hook",
                "http://user:pass@93.184.216.34/hook",
                "ftp://93.184.216.34/hook",
                "not-a-url"
        }) {
            assertThatThrownBy(() -> WebhookUrlValidator.validate(url, "url"))
                    .as(url)
                    .isInstanceOf(ApiException.class);
        }
    }

    @Test
    void acceptsPublicHttpAndHttpsAddresses() {
        assertThat(WebhookUrlValidator.validate("https://93.184.216.34/hooks", "url"))
                .isEqualTo("https://93.184.216.34/hooks");
        assertThat(WebhookUrlValidator.validate("http://93.184.216.34:8080/hooks", "url"))
                .isEqualTo("http://93.184.216.34:8080/hooks");
        assertThat(WebhookUrlValidator.isAllowedForDelivery("http://127.0.0.1/hook")).isFalse();
    }

    @Test
    void resolvePinsValidatedAddressesAndRejectsRebindingHostInTransportResolver() throws Exception {
        WebhookUrlValidator.ResolvedTarget target =
                WebhookUrlValidator.resolve("https://93.184.216.34/hooks", "url");
        assertThat(target.host()).isEqualTo("93.184.216.34");
        assertThat(target.port()).isEqualTo(443);
        assertThat(target.addresses()).extracting(InetAddress::getHostAddress)
                .containsExactly("93.184.216.34");

        var resolver = JdkWebhookTransport.pinnedResolver(target);
        assertThat(resolver.resolve("93.184.216.34")).extracting(InetAddress::getHostAddress)
                .containsExactly("93.184.216.34");
        assertThatThrownBy(() -> resolver.resolve("evil.example.com"))
                .isInstanceOf(UnknownHostException.class);
    }
}
