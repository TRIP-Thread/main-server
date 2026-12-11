package com.tripthread.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JwtTokenProviderTest {

    private static final String TEST_SECRET = "trip-thread-unit-test-secret-key-at-least-32-bytes-long";

    private final JwtTokenProvider provider = new JwtTokenProvider(
            new JwtProperties(TEST_SECRET, 1800, 1209600, false, "Lax")
    );

    @Test
    @DisplayName("Access Token 생성 후 AuthPrincipal로 정확히 파싱된다")
    void createAndParseAccessToken() {
        String token = provider.createAccessToken(101L, "traveler@example.com", UserRole.USER);

        AuthPrincipal principal = provider.parseAccessToken(token);

        assertThat(principal.userId()).isEqualTo(101L);
        assertThat(principal.email()).isEqualTo("traveler@example.com");
        assertThat(principal.role()).isEqualTo(UserRole.USER);
    }

    @Test
    @DisplayName("Refresh Token은 Access Token 파싱 시 AUTH_TOKEN_INVALID 예외가 발생한다")
    void refreshTokenRejectedAsAccessToken() {
        String refreshToken = provider.createRefreshToken(101L);

        assertThat(provider.parseRefreshTokenUserId(refreshToken)).isEqualTo(101L);
        assertThatThrownBy(() -> provider.parseAccessToken(refreshToken))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.AUTH_TOKEN_INVALID);
    }

    @Test
    @DisplayName("만료된 Access Token 파싱 시 AUTH_TOKEN_EXPIRED 예외가 발생한다")
    void expiredAccessTokenThrowsExpiredCode() {
        JwtTokenProvider expiredProvider = new JwtTokenProvider(
                new JwtProperties(TEST_SECRET, -10, 1209600, false, "Lax")
        );
        String expiredToken = expiredProvider.createAccessToken(101L, "traveler@example.com", UserRole.USER);

        assertThatThrownBy(() -> provider.parseAccessToken(expiredToken))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.AUTH_TOKEN_EXPIRED);
    }

    @Test
    @DisplayName("동일 시점에 생성한 Refresh Token도 jti로 인해 서로 다른 SHA-256 해시를 가진다")
    void refreshTokensHaveDistinctHashes() {
        String first = provider.createRefreshToken(101L);
        String second = provider.createRefreshToken(101L);

        String hash1 = provider.sha256Hex(first);
        String hash2 = provider.sha256Hex(second);

        assertThat(hash1).hasSize(64);
        assertThat(hash1).isNotEqualTo(hash2);
    }
}
