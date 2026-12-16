package com.tripthread.domain.auth.service;

import com.tripthread.domain.auth.dto.response.SendEmailVerificationResponse;
import com.tripthread.domain.auth.dto.response.VerifyEmailVerificationResponse;
import com.tripthread.domain.auth.enums.EmailVerificationPurpose;

public interface AuthService {

    boolean isEmailAvailable(String email);

    boolean isNicknameAvailable(String nickname);

    SendEmailVerificationResponse sendEmailVerification(String email, EmailVerificationPurpose purpose);

    VerifyEmailVerificationResponse verifyEmailVerification(String email, EmailVerificationPurpose purpose, String code);
}
