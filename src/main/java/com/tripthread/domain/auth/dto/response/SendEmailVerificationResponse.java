package com.tripthread.domain.auth.dto.response;

import com.tripthread.domain.auth.enums.EmailVerificationPurpose;

public record SendEmailVerificationResponse(
        String email,
        EmailVerificationPurpose purpose,
        int expiresInSeconds,
        int cooldownSeconds
) {
}
