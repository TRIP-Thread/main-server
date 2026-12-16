package com.tripthread.domain.auth.service;

import static com.tripthread.domain.auth.enums.EmailVerificationPurpose.PASSWORD_RESET;
import static com.tripthread.domain.auth.enums.EmailVerificationPurpose.SIGNUP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import org.junit.jupiter.api.Test;

class EmailVerificationTokenTest {

    private final JwtProperties properties =
            new JwtProperties("test-key-for-auth-proof-with-at-least-32-bytes", 1800, 1209600, false, "Lax");
    private final EmailVerificationToken tokenService = new EmailVerificationToken(properties);

    @Test
    void acceptsOnlyTheIssuedVerificationPurposeAndSignature() {
        String signupToken = tokenService.issue(42, SIGNUP);

        assertThat(tokenService.requireVerificationId(signupToken, SIGNUP)).isEqualTo(42);
        assertThatThrownBy(() -> tokenService.requireVerificationId(signupToken, PASSWORD_RESET))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTH_EMAIL_NOT_VERIFIED));
        assertThatThrownBy(() -> tokenService.requireVerificationId(signupToken + "tampered", SIGNUP))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTH_EMAIL_NOT_VERIFIED));
    }

    @Test
    void rejectsTokenTypeConfusionInBothDirections() {
        var jwtProvider = new JwtTokenProvider(properties);
        String refreshToken = jwtProvider.createRefreshToken(42L);
        String signupToken = tokenService.issue(42, SIGNUP);

        assertThatThrownBy(() -> tokenService.requireVerificationId(refreshToken, SIGNUP))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTH_EMAIL_NOT_VERIFIED));
        assertThatThrownBy(() -> jwtProvider.parseRefreshTokenUserId(signupToken))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTH_REFRESH_TOKEN_INVALID));
        assertThatThrownBy(() -> jwtProvider.parseAccessToken(signupToken))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTH_TOKEN_INVALID));
    }
}
