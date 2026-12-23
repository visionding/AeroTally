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

    public void consume(long tenantId, String quotaKey, String operation, String requestHash) {
        post("/internal/v1/quota/try-consume", tenantId, quotaKey, operation, requestHash, QuotaConsumeDto.class);
    }

    public void release(long tenantId, String quotaKey, String operation, String requestHash) {
        post("/internal/v1/quota/release", tenantId, quotaKey, operation, requestHash, QuotaReleaseDto.class);
    }

    private <T> void post(String uri, long tenantId, String quotaKey, String operation, String requestHash,
                          Class<T> dataType) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", "tn_" + tenantId);
        if ("/internal/v1/quota/try-consume".equals(uri)) {
            body.put("units", 1);
        }
        body.put("idempotencyKey", quotaKey);
        body.put("operation", operation);
        body.put("requestHash", requestHash);
        try {
            Envelope<T> response = restClient.post()
                    .uri(uri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (response == null || response.data() == null) {
                throw new ApiException(ErrorCode.QUOTA_UNAVAILABLE, "配额服务暂不可用，请稍后重试");
            }
            if (response.data() instanceof QuotaConsumeDto consume
                    && !Boolean.TRUE.equals(consume.allowed())) {
                throw new ApiException(ErrorCode.QUOTA_UNAVAILABLE, "配额服务暂不可用，请稍后重试");
            }
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            if (status == 429) {
                throw new ApiException(ErrorCode.QUOTA_EXCEEDED, "本月计算配额已用尽");
            }
            if (status == 409) {
                throw new ApiException(ErrorCode.CONFLICT, "配额幂等请求冲突");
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

    private record QuotaReleaseDto(boolean released, boolean duplicate, int used, int quota, int remaining) {
    }
}
