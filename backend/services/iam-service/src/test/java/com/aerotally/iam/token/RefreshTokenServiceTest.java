package com.aerotally.iam.token;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.iam.config.AuthProperties;
import com.aerotally.iam.domain.entity.RefreshToken;
import com.aerotally.iam.domain.mapper.RefreshTokenMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RefreshTokenServiceTest {

    private RefreshTokenMapper mapper;
    private RefreshTokenService service;

    @BeforeEach
    void setUp() {
        mapper = mock(RefreshTokenMapper.class);
        AuthProperties properties = new AuthProperties();
        properties.setRefreshTtl(Duration.ofDays(7));
        service = new RefreshTokenService(mapper, properties);
    }

    @Test
    void issueStoresOnlyHash() {
        RefreshTokenService.Issued issued = service.issue(2L, 1L, 3L);

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(mapper).insert(captor.capture());
        RefreshToken saved = captor.getValue();
        assertThat(issued.rawToken()).isNotBlank().isNotEqualTo(saved.getTokenHash());
        assertThat(saved.getTokenHash()).isEqualTo(RefreshTokenService.hash(issued.rawToken())).hasSize(64);
        assertThat(saved.getUserId()).isEqualTo(2L);
        assertThat(saved.getTenantId()).isEqualTo(1L);
        assertThat(saved.getMembershipId()).isEqualTo(3L);
        assertThat(saved.getFamilyId()).isNotBlank();
        assertThat(saved.getExpiresAt()).isAfter(OffsetDateTime.now(ZoneOffset.UTC).plusDays(6));
    }

    @Test
    void rotateMarksOldTokenAndIssuesNextInSameFamily() {
        RefreshToken current = token(1L, "hash-old", "family-1", OffsetDateTime.now(ZoneOffset.UTC).plusDays(1));
        when(mapper.selectOne(any())).thenReturn(current);
        when(mapper.markRotated(eq(1L), any(), anyString())).thenReturn(1);

        RefreshTokenService.Rotation rotation = service.rotate("raw-old");

        assertThat(rotation.userId()).isEqualTo(2L);
        assertThat(rotation.tenantId()).isEqualTo(1L);
        assertThat(rotation.membershipId()).isEqualTo(3L);
        assertThat(rotation.rawToken()).isNotBlank();
        String nextHash = RefreshTokenService.hash(rotation.rawToken());
        verify(mapper).markRotated(eq(1L), any(), eq(nextHash));
        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getFamilyId()).isEqualTo("family-1");
        assertThat(captor.getValue().getTokenHash()).isEqualTo(nextHash);
    }

    @Test
    void presentingRotatedOrRevokedTokenRevokesWholeFamily() {
        RefreshToken current = token(1L, "hash-old", "family-1", OffsetDateTime.now(ZoneOffset.UTC).plusDays(1));
        current.setRevokedAt(OffsetDateTime.now(ZoneOffset.UTC));
        when(mapper.selectOne(any())).thenReturn(current);

        assertThatThrownBy(() -> service.rotate("raw-old"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).errorCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);

        verify(mapper).revokeFamily(eq("family-1"), any());
        verify(mapper, never()).markRotated(anyLong(), any(), anyString());
        verify(mapper, never()).insert(any(RefreshToken.class));
    }

    @Test
    void expiredTokenRevokesFamily() {
        RefreshToken current = token(1L, "hash-old", "family-1", OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        when(mapper.selectOne(any())).thenReturn(current);

        assertThatThrownBy(() -> service.rotate("raw-old")).isInstanceOf(ApiException.class);

        verify(mapper).revokeFamily(eq("family-1"), any());
        verify(mapper, never()).insert(any(RefreshToken.class));
    }

    @Test
    void losingConcurrentRotationRaceRevokesFamily() {
        RefreshToken current = token(1L, "hash-old", "family-1", OffsetDateTime.now(ZoneOffset.UTC).plusDays(1));
        when(mapper.selectOne(any())).thenReturn(current);
        when(mapper.markRotated(eq(1L), any(), anyString())).thenReturn(0);

        assertThatThrownBy(() -> service.rotate("raw-old")).isInstanceOf(ApiException.class);

        verify(mapper).revokeFamily(eq("family-1"), any());
        verify(mapper, never()).insert(any(RefreshToken.class));
    }

    @Test
    void unknownOrBlankTokenIsRejected() {
        when(mapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> service.rotate("unknown")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.rotate(" ")).isInstanceOf(ApiException.class);
    }

    @Test
    void revokeByRawRevokesFamily() {
        RefreshToken current = token(1L, "hash-old", "family-1", OffsetDateTime.now(ZoneOffset.UTC).plusDays(1));
        when(mapper.selectOne(any())).thenReturn(current);

        service.revokeByRaw("raw-old");

        verify(mapper).revokeFamily(eq("family-1"), any());
    }

    private RefreshToken token(long id, String hash, String family, OffsetDateTime expiresAt) {
        RefreshToken token = new RefreshToken();
        token.setId(id);
        token.setUserId(2L);
        token.setTenantId(1L);
        token.setMembershipId(3L);
        token.setTokenHash(hash);
        token.setFamilyId(family);
        token.setExpiresAt(expiresAt);
        return token;
    }
}
