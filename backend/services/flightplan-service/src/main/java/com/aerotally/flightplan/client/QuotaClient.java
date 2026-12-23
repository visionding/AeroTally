package com.aerotally.flightplan.client;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class QuotaClient {

    private final RestClient restClient;

    public QuotaClient(@Qualifier("iamRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    public void consume(long tenantId, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", "tn_" + tenantId);
        body.put("units", 1);
        body.put("idempotencyKey", idempotencyKey);
        try {
            Envelope<QuotaConsumeDto> response = restClient.post()
                    .uri("/internal/v1/quota/try-consume")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (response == null || response.data() == null || !Boolean.TRUE.equals(response.data().allowed())) {
                throw new ApiException(ErrorCode.QUOTA_UNAVAILABLE, "配额服务暂不可用，请稍后重试");
            }
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 429) {
                throw new ApiException(ErrorCode.QUOTA_EXCEEDED, "本月计算配额已用尽");
            }
            throw new ApiException(ErrorCode.QUOTA_UNAVAILABLE, "配额服务暂不可用，请稍后重试");
        } catch (ResourceAccessException ex) {
            throw new ApiException(ErrorCode.QUOTA_UNAVAILABLE, "配额服务暂不可用，请稍后重试");
        }
    }

    private record Envelope<T>(String code, String message, T data, String traceId) {
    }

    private record QuotaConsumeDto(boolean allowed, boolean duplicate, int used, int quota, int remaining) {
    }
}
