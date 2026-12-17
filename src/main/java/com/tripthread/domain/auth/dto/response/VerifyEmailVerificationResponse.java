package com.tripthread.domain.auth.dto.response;

import com.tripthread.domain.auth.enums.EmailVerificationPurpose;

public record VerifyEmailVerificationResponse(
        String email,
        EmailVerificationPurpose purpose,
        boolean verified,
        String verificationToken
) {
}
