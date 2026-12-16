package com.tripthread.domain.auth.service;

import com.tripthread.domain.auth.domain.EmailVerificationCode;
import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import com.tripthread.domain.auth.mapper.EmailVerificationCodeMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EmailVerificationCodeStore {

    static final int EXPIRES_IN_SECONDS = 300;
    static final int COOLDOWN_SECONDS = 60;
    private static final int MAX_FAILED_ATTEMPTS = 5;

    private final EmailVerificationCodeMapper mapper;

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public void reserve(String email, EmailVerificationPurpose purpose, String codeHash) {
        var latest = mapper.findLatestForUpdate(email, purpose);
        LocalDateTime now = mapper.currentTime();
        latest.ifPresent(code -> checkCooldown(code.createdAt(), now));
        mapper.insert(email, purpose, codeHash, now, now.plusSeconds(EXPIRES_IN_SECONDS));
    }

    // 실패 횟수까지 커밋한 후 호출자가 검증 오류를 BusinessException으로 변환한다.
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.REPEATABLE_READ)
    public Optional<ErrorCode> verify(String email, EmailVerificationPurpose purpose, String codeHash) {
        var issued = mapper.findLatestForUpdate(email, purpose);
        if (issued.isEmpty()) {
            return Optional.of(ErrorCode.AUTH_EMAIL_CODE_INVALID);
        }
        EmailVerificationCode latest = issued.get();
        if (latest.usedAt() == null && latest.failedAttempts() >= MAX_FAILED_ATTEMPTS) {
            return Optional.of(ErrorCode.AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED);
        }
        boolean matches = MessageDigest.isEqual(
                latest.codeHash().getBytes(StandardCharsets.US_ASCII),
                codeHash.getBytes(StandardCharsets.US_ASCII)
        );
        if (latest.usedAt() != null) {
            return Optional.of(matches
                    ? ErrorCode.AUTH_EMAIL_CODE_ALREADY_USED
                    : ErrorCode.AUTH_EMAIL_CODE_INVALID);
        }

        LocalDateTime now = mapper.currentTime();
        if (latest.expiresAt().isBefore(now)) {
            return Optional.of(ErrorCode.AUTH_EMAIL_CODE_EXPIRED);
        }
        if (!matches) {
            if (mapper.incrementFailedAttempts(latest.id()) != 1) {
                throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
            }
            return Optional.of(latest.failedAttempts() + 1 >= MAX_FAILED_ATTEMPTS
                    ? ErrorCode.AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED
                    : ErrorCode.AUTH_EMAIL_CODE_INVALID);
        }
        if (latest.verifiedAt() == null) {
            mapper.markVerified(latest.id(), now);
        }
        return Optional.empty();
    }

    private void checkCooldown(LocalDateTime createdAt, LocalDateTime now) {
        LocalDateTime nextAllowedAt = createdAt.plusSeconds(COOLDOWN_SECONDS);
        if (now.isBefore(nextAllowedAt)) {
            long retryAfter = Duration.between(now, nextAllowedAt).toSeconds();
            throw new BusinessException(ErrorCode.AUTH_EMAIL_COOLDOWN, Map.of("retryAfterSeconds", retryAfter));
        }
    }
}
