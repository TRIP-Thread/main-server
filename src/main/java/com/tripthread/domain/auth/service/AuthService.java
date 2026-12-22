package com.tripthread.domain.auth.service;

import com.tripthread.domain.auth.dto.AuthSession;
import com.tripthread.domain.auth.dto.request.LoginRequest;
import com.tripthread.domain.auth.dto.request.PasswordResetRequest;
import com.tripthread.domain.auth.dto.request.SignupRequest;
import com.tripthread.domain.auth.dto.response.SendEmailVerificationResponse;
import com.tripthread.domain.auth.dto.response.SignupResponse;
import com.tripthread.domain.auth.dto.response.VerifyEmailVerificationResponse;
import com.tripthread.domain.auth.enums.EmailVerificationPurpose;

public interface AuthService {

    boolean isEmailAvailable(String email);

    boolean isNicknameAvailable(String nickname);

    SendEmailVerificationResponse sendEmailVerification(String email, EmailVerificationPurpose purpose);

    VerifyEmailVerificationResponse verifyEmailVerification(String email, EmailVerificationPurpose purpose, String code);

    SignupResponse signup(SignupRequest request);

    AuthSession login(LoginRequest request);

    AuthSession reissue(String refreshToken);

    void logout(long userId, String refreshToken);

    void revokeAllRefreshTokens(long userId);

    void resetPassword(PasswordResetRequest request);
}
