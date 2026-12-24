package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.domain.entity.ApiKeyEntity;
import com.aerotally.iam.domain.entity.UserAccount;
import com.aerotally.iam.domain.mapper.ApiKeyMapper;
import com.aerotally.iam.domain.mapper.MembershipView;
import com.aerotally.iam.domain.mapper.TenantMemberMapper;
import com.aerotally.iam.domain.mapper.UserAccountMapper;
import com.aerotally.iam.generated.model.ApiKey;
import com.aerotally.iam.generated.model.ApiKeyExchangeResponse;
import com.aerotally.iam.generated.model.ApiKeyList;
import com.aerotally.iam.generated.model.ApiKeyScope;
import com.aerotally.iam.generated.model.CreateApiKeyRequest;
import com.aerotally.iam.generated.model.CreateApiKeyResponse;
import com.aerotally.iam.generated.model.MessageResponse;
import com.aerotally.iam.token.JwtService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Tenant API key lifecycle and key-to-token exchange for gateway authentication.
 */
@Service
public class ApiKeyService {

    private static final String ID_PREFIX = "ak";
    private static final String TOKEN_PREFIX = "atk_";
    private static final int MAX_KEYS_PER_TENANT = 100;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ApiKeyMapper apiKeyMapper;
    private final UserAccountMapper userAccountMapper;
    private final TenantMemberMapper tenantMemberMapper;
    private final JwtService jwtService;
    private final ObjectMapper objectMapper;

    public ApiKeyService(ApiKeyMapper apiKeyMapper,
                         UserAccountMapper userAccountMapper,
                         TenantMemberMapper tenantMemberMapper,
                         JwtService jwtService,
                         ObjectMapper objectMapper) {
        this.apiKeyMapper = apiKeyMapper;
        this.userAccountMapper = userAccountMapper;
        this.tenantMemberMapper = tenantMemberMapper;
        this.jwtService = jwtService;
        this.objectMapper = objectMapper;
    }

    public ApiKeyList list(AuthUser actor) {
        long tenantId = requireTenant(actor);
        List<ApiKey> items = apiKeyMapper.selectList(new LambdaQueryWrapper<ApiKeyEntity>()
                        .eq(ApiKeyEntity::getTenantId, tenantId)
                        .orderByDesc(ApiKeyEntity::getCreatedAt)
                        .orderByDesc(ApiKeyEntity::getId))
                .stream()
                .map(this::toModel)
                .toList();
        return new ApiKeyList().items(items);
    }

    public CreateApiKeyResponse create(AuthUser actor, CreateApiKeyRequest request) {
        long tenantId = requireTenant(actor);
        if (request == null) {
            throw validation("request", "请求体不能为空");
        }
        String name = request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty() || name.length() > 50) {
            throw validation("name", "名称必填且不超过 50 个字符");
        }
        List<String> scopes = normalizeScopes(request.getScopes());
        OffsetDateTime expiresAt = request.getExpiresAt() == null
                ? null : request.getExpiresAt().withOffsetSameInstant(ZoneOffset.UTC);
        if (expiresAt != null && !expiresAt.isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            throw validation("expiresAt", "过期时间必须晚于当前时间");
        }
        Long count = apiKeyMapper.selectCount(new LambdaQueryWrapper<ApiKeyEntity>()
                .eq(ApiKeyEntity::getTenantId, tenantId)
                .isNull(ApiKeyEntity::getRevokedAt));
        if (count != null && count >= MAX_KEYS_PER_TENANT) {
            throw new ApiException(ErrorCode.CONFLICT, "API Key 数量已达上限，请先吊销不再使用的 Key");
        }

        String prefix = TOKEN_PREFIX + randomHex(4);
        String secret = prefix + "_" + Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(32));
        ApiKeyEntity entity = new ApiKeyEntity();
        entity.setTenantId(tenantId);
        entity.setName(name);
        entity.setPrefix(prefix);
        entity.setKeyHash(sha256(secret));
        entity.setScopes(writeScopes(scopes));
        entity.setExpiresAt(expiresAt);
        entity.setCreatedBy(actor.userId());
        entity.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        apiKeyMapper.insert(entity);

        return new CreateApiKeyResponse().apiKey(toModel(entity)).secret(secret);
    }

    public MessageResponse revoke(AuthUser actor, String rawId) {
        long tenantId = requireTenant(actor);
        long id = decodeId(rawId);
        ApiKeyEntity entity = apiKeyMapper.selectOne(new LambdaQueryWrapper<ApiKeyEntity>()
                .eq(ApiKeyEntity::getId, id)
                .eq(ApiKeyEntity::getTenantId, tenantId));
        if (entity == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "API Key 不存在");
        }
        if (entity.getRevokedAt() == null) {
            entity.setRevokedAt(OffsetDateTime.now(ZoneOffset.UTC));
            apiKeyMapper.updateById(entity);
        }
        return new MessageResponse().message("API Key 已吊销");
    }

    /**
     * Validates the raw key and exchanges it for a short-lived access token carrying only the key's scopes.
     */
    public ApiKeyExchangeResponse exchange(String rawKey) {
        if (rawKey == null || rawKey.isBlank() || rawKey.length() < 8 || rawKey.length() > 128) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "API Key 无效或已过期");
        }
        ApiKeyEntity entity = apiKeyMapper.selectOne(new LambdaQueryWrapper<ApiKeyEntity>()
                .eq(ApiKeyEntity::getKeyHash, sha256(rawKey.trim())));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (entity == null || entity.getRevokedAt() != null
                || (entity.getExpiresAt() != null && !entity.getExpiresAt().isAfter(now))) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "API Key 无效或已过期");
        }
        UserAccount creator = userAccountMapper.selectById(entity.getCreatedBy());
        if (creator == null || !"ACTIVE".equals(creator.getStatus())) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "API Key 已失效");
        }
        MembershipView membership = tenantMemberMapper.findActiveMembership(creator.getId(), entity.getTenantId());
        if (membership == null || !membership.tenantActive()) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "API Key 所在租户不可用");
        }
        List<String> scopes = readScopes(entity.getScopes());
        if (scopes.isEmpty()) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "API Key 未配置有效权限范围");
        }
        String accessToken = jwtService.issueApiKeyToken(creator, membership, scopes);
        entity.setLastUsedAt(now);
        apiKeyMapper.updateById(entity);
        return new ApiKeyExchangeResponse()
                .accessToken(accessToken)
                .tokenType("Bearer")
                .expiresIn(jwtService.accessTtl().getSeconds());
    }

    private ApiKey toModel(ApiKeyEntity entity) {
        ApiKey model = new ApiKey();
        model.setId(PublicId.encode(ID_PREFIX, entity.getId()));
        model.setName(entity.getName());
        model.setPrefix(entity.getPrefix());
        model.setScopes(readScopes(entity.getScopes()).stream().map(ApiKeyScope::fromValue).toList());
        model.setExpiresAt(entity.getExpiresAt());
        model.setLastUsedAt(entity.getLastUsedAt());
        model.setCreatedAt(entity.getCreatedAt());
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (entity.getRevokedAt() != null) {
            model.setStatus(ApiKey.StatusEnum.REVOKED);
        } else if (entity.getExpiresAt() != null && !entity.getExpiresAt().isAfter(now)) {
            model.setStatus(ApiKey.StatusEnum.EXPIRED);
        } else {
            model.setStatus(ApiKey.StatusEnum.ACTIVE);
        }
        return model;
    }

    private List<String> normalizeScopes(java.util.Collection<ApiKeyScope> requested) {
        if (requested == null || requested.isEmpty()) {
            throw validation("scopes", "至少选择一个权限范围");
        }
        Set<String> allowed = Set.of(
                "flightplan:read", "flightplan:create", "flightplan:update", "flightplan:delete",
                "flightplan:export", "fleet:read", "fleet:write", "navdata:read");
        Set<String> scopes = new LinkedHashSet<>();
        for (ApiKeyScope scope : requested) {
            if (scope == null) {
                continue;
            }
            String value = scope.getValue().toLowerCase(Locale.ROOT);
            if (!allowed.contains(value)) {
                throw validation("scopes", "包含不支持的权限范围：" + scope.getValue());
            }
            scopes.add(value);
        }
        if (scopes.isEmpty()) {
            throw validation("scopes", "至少选择一个权限范围");
        }
        return List.copyOf(scopes);
    }

    private String writeScopes(List<String> scopes) {
        try {
            return objectMapper.writeValueAsString(scopes);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize API key scopes", ex);
        }
    }

    private List<String> readScopes(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() { });
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    private static long requireTenant(AuthUser actor) {
        if (actor == null || actor.tenantId() == null) {
            throw new ApiException(ErrorCode.FORBIDDEN, "请先选择租户");
        }
        return actor.tenantId();
    }

    private static long decodeId(String rawId) {
        try {
            return PublicId.decode(ID_PREFIX, rawId);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.NOT_FOUND, "API Key 不存在");
        }
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }

    private static byte[] randomBytes(int size) {
        byte[] bytes = new byte[size];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    private static String randomHex(int bytes) {
        return HexFormat.of().formatHex(randomBytes(bytes));
    }

    static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
