package com.aerotally.iam.token;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.iam.config.AuthProperties;
import com.aerotally.iam.domain.entity.RefreshToken;
import com.aerotally.iam.domain.mapper.RefreshTokenMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Opaque refresh tokens stored only as SHA-256 hashes; rotation with family-level reuse detection.
 */
@Service
public class RefreshTokenService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final RefreshTokenMapper mapper;
    private final AuthProperties properties;

    public RefreshTokenService(RefreshTokenMapper mapper, AuthProperties properties) {
        this.mapper = mapper;
        this.properties = properties;
    }

    public record Issued(String rawToken, RefreshToken entity) {
    }

    public record Rotation(String rawToken, long userId, Long tenantId, Long membershipId) {
    }

    @Transactional
    public Issued issue(long userId, Long tenantId, Long membershipId) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String raw = newOpaqueToken();
        RefreshToken token = new RefreshToken();
        token.setUserId(userId);
        token.setTenantId(tenantId);
        token.setMembershipId(membershipId);
        token.setTokenHash(hash(raw));
        token.setFamilyId(UUID.randomUUID().toString());
        token.setExpiresAt(now.plus(properties.getRefreshTtl()));
        token.setCreatedAt(now);
        mapper.insert(token);
        return new Issued(raw, token);
    }

    /**
     * Rotates an opaque refresh token. Presenting an already-rotated/revoked token revokes the whole family.
     * No-rollback keeps the family revocation even though the call fails with 401.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Rotation rotate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "登录已失效，请重新登录");
        }
        String tokenHash = hash(rawToken);
        RefreshToken current = mapper.selectOne(new LambdaQueryWrapper<RefreshToken>()
                .eq(RefreshToken::getTokenHash, tokenHash));
        if (current == null) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "登录已失效，请重新登录");
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (current.getRevokedAt() != null || current.getReplacedByHash() != null) {
            mapper.revokeFamily(current.getFamilyId(), now);
            throw new ApiException(ErrorCode.UNAUTHORIZED, "会话已失效，请重新登录");
        }
        if (!current.getExpiresAt().isAfter(now)) {
            mapper.revokeFamily(current.getFamilyId(), now);
            throw new ApiException(ErrorCode.UNAUTHORIZED, "登录已过期，请重新登录");
        }

        String nextRaw = newOpaqueToken();
        String nextHash = hash(nextRaw);
        int updated = mapper.markRotated(current.getId(), now, nextHash);
        if (updated == 0) {
            // Lost a concurrent rotation race: treat as reuse and revoke the family.
            mapper.revokeFamily(current.getFamilyId(), now);
            throw new ApiException(ErrorCode.UNAUTHORIZED, "会话已失效，请重新登录");
        }

        RefreshToken next = new RefreshToken();
        next.setUserId(current.getUserId());
        next.setTenantId(current.getTenantId());
        next.setMembershipId(current.getMembershipId());
        next.setTokenHash(nextHash);
        next.setFamilyId(current.getFamilyId());
        next.setExpiresAt(now.plus(properties.getRefreshTtl()));
        next.setCreatedAt(now);
        mapper.insert(next);
        return new Rotation(nextRaw, current.getUserId(), current.getTenantId(), current.getMembershipId());
    }

    @Transactional
    public void revokeByRaw(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        RefreshToken current = mapper.selectOne(new LambdaQueryWrapper<RefreshToken>()
                .eq(RefreshToken::getTokenHash, hash(rawToken)));
        if (current != null) {
            mapper.revokeFamily(current.getFamilyId(), OffsetDateTime.now(ZoneOffset.UTC));
        }
    }

    @Transactional
    public void revokeForMembership(long membershipId) {
        mapper.revokeByMembership(membershipId, OffsetDateTime.now(ZoneOffset.UTC));
    }

    public Duration refreshTtl() {
        return properties.getRefreshTtl();
    }

    private String newOpaqueToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String hash(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
