package com.tripthread.domain.auth.domain;

import java.time.LocalDateTime;

public record EmailVerificationCode(
        long id,
        String codeHash,
        LocalDateTime expiresAt,
        LocalDateTime verifiedAt,
        LocalDateTime usedAt,
        LocalDateTime createdAt,
        int failedAttempts
) {
}
