package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.iam.domain.mapper.QuotaMapper;
import com.aerotally.iam.generated.model.QuotaConsume;
import com.aerotally.iam.generated.model.QuotaConsumeRequest;
import com.aerotally.iam.generated.model.QuotaRelease;
import com.aerotally.iam.generated.model.QuotaReleaseRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Synchronous calculation quota deduction backed by an atomic conditional update on
 * tenant_subscription plus an operation/request-bound idempotency ledger.
 */
@Service
public class QuotaService {

    private static final String TENANT_ID_PREFIX = "tn";
    private static final Pattern OPERATION_PATTERN = Pattern.compile("^[A-Z][A-Z0-9_]{0,63}$");
    private static final Pattern REQUEST_HASH_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    private final QuotaMapper quotaMapper;
    private final TransactionTemplate transactionTemplate;

    public QuotaService(QuotaMapper quotaMapper, TransactionTemplate transactionTemplate) {
        this.quotaMapper = quotaMapper;
        this.transactionTemplate = transactionTemplate;
    }

    public QuotaConsume tryConsume(QuotaConsumeRequest request) {
        if (request == null) {
            throw requestInvalid();
        }
        ValidatedKey validated = validateKey(request.getTenantId(), request.getIdempotencyKey(),
                request.getOperation(), request.getRequestHash());
        if (request.getUnits() == null || request.getUnits() != 1) {
            throw validation("units", "units 仅支持 1");
        }
        QuotaMapper.QuotaIdempotency existing = quotaMapper.findIdempotency(validated.tenantId(), validated.key());
        if (existing != null) {
            return replay(validated, existing);
        }
        try {
            return transactionTemplate.execute(status -> {
                QuotaMapper.QuotaState state = quotaMapper.findState(validated.tenantId());
                if (state == null) {
                    throw new ApiException(ErrorCode.QUOTA_UNAVAILABLE, "租户订阅或配额信息不可用");
                }
                int updated = quotaMapper.consumeIfAvailable(validated.tenantId(), 1);
                if (updated == 0) {
                    throw new ApiException(ErrorCode.QUOTA_EXCEEDED, "本月计算配额已用尽");
                }
                QuotaMapper.QuotaState after = quotaMapper.findState(validated.tenantId());
                quotaMapper.insertIdempotency(validated.tenantId(), validated.key(), 1,
                        after.usedCalcCount(), after.calcQuota(), validated.operation(), validated.requestHash());
                return new QuotaConsume()
                        .allowed(true)
                        .duplicate(false)
                        .used(after.usedCalcCount())
                        .quota(after.calcQuota())
                        .remaining(Math.max(0, after.calcQuota() - after.usedCalcCount()));
            });
        } catch (DataIntegrityViolationException ex) {
            QuotaMapper.QuotaIdempotency raced = quotaMapper.findIdempotency(validated.tenantId(), validated.key());
            if (raced != null) {
                return replay(validated, raced);
            }
            throw ex;
        }
    }

    public QuotaRelease release(QuotaReleaseRequest request) {
        if (request == null) {
            throw requestInvalid();
        }
        ValidatedKey validated = validateKey(request.getTenantId(), request.getIdempotencyKey(),
                request.getOperation(), request.getRequestHash());
        QuotaMapper.QuotaIdempotency existing = quotaMapper.findIdempotency(validated.tenantId(), validated.key());
        if (existing == null) {
            QuotaMapper.QuotaState state = quotaMapper.findState(validated.tenantId());
            if (state == null) {
                throw new ApiException(ErrorCode.QUOTA_UNAVAILABLE, "租户订阅或配额信息不可用");
            }
            return new QuotaRelease()
                    .released(false)
                    .duplicate(false)
                    .used(state.usedCalcCount())
                    .quota(state.calcQuota())
                    .remaining(Math.max(0, state.calcQuota() - state.usedCalcCount()));
        }
        requireBinding(validated, existing);
        if (existing.refunded()) {
            return releaseResponse(validated.tenantId(), existing, false, true);
        }
        return transactionTemplate.execute(status -> {
            int marked = quotaMapper.markRefunded(validated.tenantId(), validated.key());
            if (marked == 0) {
                return releaseResponse(validated.tenantId(), existing, false, true);
            }
            quotaMapper.decreaseUsed(validated.tenantId(), existing.units());
            QuotaMapper.QuotaState after = quotaMapper.findState(validated.tenantId());
            return toRelease(after, existing, true, false);
        });
    }

    private QuotaConsume replay(ValidatedKey validated, QuotaMapper.QuotaIdempotency existing) {
        requireBinding(validated, existing);
        if (existing.refunded()) {
            throw new ApiException(ErrorCode.CONFLICT, "幂等记录已退款，请使用新的幂等键");
        }
        // Re-check that the subscription is still active before replaying a cached success.
        QuotaMapper.QuotaState state = quotaMapper.findState(validated.tenantId());
        if (state == null) {
            throw new ApiException(ErrorCode.QUOTA_UNAVAILABLE, "租户订阅或配额信息不可用");
        }
        return new QuotaConsume()
                .allowed(true)
                .duplicate(true)
                .used(existing.usedAfter())
                .quota(existing.quotaAfter())
                .remaining(Math.max(0, existing.quotaAfter() - existing.usedAfter()));
    }

    private static void requireBinding(ValidatedKey validated, QuotaMapper.QuotaIdempotency existing) {
        if (!validated.operation().equals(existing.operation())
                || !validated.requestHash().equals(existing.requestHash())) {
            throw new ApiException(ErrorCode.CONFLICT, "幂等键已绑定其他操作或请求内容");
        }
    }

    private QuotaRelease releaseResponse(long tenantId, QuotaMapper.QuotaIdempotency existing,
                                         boolean released, boolean duplicate) {
        QuotaMapper.QuotaState state = quotaMapper.findState(tenantId);
        return toRelease(state, existing, released, duplicate);
    }

    private static QuotaRelease toRelease(QuotaMapper.QuotaState state, QuotaMapper.QuotaIdempotency existing,
                                          boolean released, boolean duplicate) {
        int used = state != null ? state.usedCalcCount() : Math.max(0, existing.usedAfter() - existing.units());
        int quota = state != null ? state.calcQuota() : existing.quotaAfter();
        return new QuotaRelease()
                .released(released)
                .duplicate(duplicate)
                .used(used)
                .quota(quota)
                .remaining(Math.max(0, quota - used));
    }

    private static ValidatedKey validateKey(String tenantPublicId, String idempotencyKey,
                                            String operation, String requestHash) {
        if (tenantPublicId == null || tenantPublicId.isBlank()) {
            throw validation("tenantId", "tenantId 为必填");
        }
        long tenantId;
        try {
            tenantId = PublicId.decode(TENANT_ID_PREFIX, tenantPublicId);
        } catch (IllegalArgumentException ex) {
            throw validation("tenantId", "tenantId 格式无效");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw validation("idempotencyKey", "idempotencyKey 为必填");
        }
        if (idempotencyKey.length() > 128) {
            throw validation("idempotencyKey", "idempotencyKey 最长为 128 字符");
        }
        if (operation == null || !OPERATION_PATTERN.matcher(operation).matches()) {
            throw validation("operation", "operation 格式无效");
        }
        if (requestHash == null || !REQUEST_HASH_PATTERN.matcher(requestHash).matches()) {
            throw validation("requestHash", "requestHash 必须为 64 位小写十六进制 SHA-256");
        }
        return new ValidatedKey(tenantId, idempotencyKey, operation, requestHash);
    }

    private static ApiException requestInvalid() {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue("request", "请求体不能为空")));
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }

    private record ValidatedKey(long tenantId, String key, String operation, String requestHash) {
    }
}
