package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.iam.domain.mapper.QuotaMapper;
import com.aerotally.iam.generated.model.QuotaConsume;
import com.aerotally.iam.generated.model.QuotaConsumeRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Synchronous calculation quota deduction backed by an atomic conditional update on
 * tenant_subscription plus a per-tenant idempotency ledger.
 */
@Service
public class QuotaService {

    private static final String TENANT_ID_PREFIX = "tn";

    private final QuotaMapper quotaMapper;
    private final TransactionTemplate transactionTemplate;

    public QuotaService(QuotaMapper quotaMapper, TransactionTemplate transactionTemplate) {
        this.quotaMapper = quotaMapper;
        this.transactionTemplate = transactionTemplate;
    }

    public QuotaConsume tryConsume(QuotaConsumeRequest request) {
        if (request == null || request.getTenantId() == null || request.getUnits() == null
                || request.getIdempotencyKey() == null || request.getIdempotencyKey().isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                    List.of(new FieldIssue("request", "tenantId、units、idempotencyKey 均为必填")));
        }
        if (request.getUnits() != 1) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                    List.of(new FieldIssue("units", "units 仅支持 1")));
        }
        if (request.getIdempotencyKey().length() > 128) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                    List.of(new FieldIssue("idempotencyKey", "idempotencyKey 最长为 128 字符")));
        }
        long tenantId;
        try {
            tenantId = PublicId.decode(TENANT_ID_PREFIX, request.getTenantId());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                    List.of(new FieldIssue("tenantId", "tenantId 格式无效")));
        }
        int units = request.getUnits();
        String key = request.getIdempotencyKey();

        QuotaMapper.QuotaIdempotency existing = quotaMapper.findIdempotency(tenantId, key);
        if (existing != null) {
            return fromExisting(existing);
        }
        try {
            return transactionTemplate.execute(status -> {
                QuotaMapper.QuotaState state = quotaMapper.findState(tenantId);
                if (state == null) {
                    throw new ApiException(ErrorCode.QUOTA_UNAVAILABLE, "租户订阅或配额信息不可用");
                }
                int updated = quotaMapper.consumeIfAvailable(tenantId, units);
                if (updated == 0) {
                    throw new ApiException(ErrorCode.QUOTA_EXCEEDED, "本月计算配额已用尽");
                }
                QuotaMapper.QuotaState after = quotaMapper.findState(tenantId);
                quotaMapper.insertIdempotency(tenantId, key, units, after.usedCalcCount(), after.calcQuota());
                return new QuotaConsume()
                        .allowed(true)
                        .duplicate(false)
                        .used(after.usedCalcCount())
                        .quota(after.calcQuota())
                        .remaining(Math.max(0, after.calcQuota() - after.usedCalcCount()));
            });
        } catch (DataIntegrityViolationException ex) {
            QuotaMapper.QuotaIdempotency raced = quotaMapper.findIdempotency(tenantId, key);
            if (raced != null) {
                return fromExisting(raced);
            }
            throw ex;
        }
    }

    private static QuotaConsume fromExisting(QuotaMapper.QuotaIdempotency existing) {
        return new QuotaConsume()
                .allowed(true)
                .duplicate(true)
                .used(existing.usedAfter())
                .quota(existing.quotaAfter())
                .remaining(Math.max(0, existing.quotaAfter() - existing.usedAfter()));
    }
}
