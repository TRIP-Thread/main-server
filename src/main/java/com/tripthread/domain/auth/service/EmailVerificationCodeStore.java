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
    private static final int PASSWORD_RESET_COMPLETION_SECONDS = 300;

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
    public VerificationResult verify(String email, EmailVerificationPurpose purpose, String codeHash) {
        var issued = mapper.findLatestForUpdate(email, purpose);
        if (issued.isEmpty()) {
            return VerificationResult.failure(ErrorCode.AUTH_EMAIL_CODE_INVALID);
        }
        EmailVerificationCode latest = issued.get();
        if (latest.usedAt() == null && latest.failedAttempts() >= MAX_FAILED_ATTEMPTS) {
            return VerificationResult.failure(ErrorCode.AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED);
        }
        boolean matches = MessageDigest.isEqual(
                latest.codeHash().getBytes(StandardCharsets.US_ASCII),
                codeHash.getBytes(StandardCharsets.US_ASCII)
        );
        if (latest.usedAt() != null) {
            return VerificationResult.failure(matches
                    ? ErrorCode.AUTH_EMAIL_CODE_ALREADY_USED
                    : ErrorCode.AUTH_EMAIL_CODE_INVALID);
        }

        LocalDateTime now = mapper.currentTime();
        if (latest.expiresAt().isBefore(now)) {
            return VerificationResult.failure(ErrorCode.AUTH_EMAIL_CODE_EXPIRED);
        }
        if (!matches) {
            if (mapper.incrementFailedAttempts(latest.id()) != 1) {
                throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
            }
            return VerificationResult.failure(latest.failedAttempts() + 1 >= MAX_FAILED_ATTEMPTS
                    ? ErrorCode.AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED
                    : ErrorCode.AUTH_EMAIL_CODE_INVALID);
        }
        if (latest.verifiedAt() == null) {
            mapper.markVerified(latest.id(), now);
        }
        return new VerificationResult(latest.id(), null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void consume(String email, EmailVerificationPurpose purpose, long verificationId) {
        EmailVerificationCode latest = mapper.findLatestForUpdate(email, purpose)
                .orElseThrow(() -> new BusinessException(ErrorCode.AUTH_EMAIL_NOT_VERIFIED));
        if (latest.id() != verificationId || latest.verifiedAt() == null || latest.usedAt() != null) {
            throw new BusinessException(ErrorCode.AUTH_EMAIL_NOT_VERIFIED);
        }
        LocalDateTime now = mapper.currentTime();
        if (purpose == EmailVerificationPurpose.PASSWORD_RESET
                && !now.isBefore(latest.verifiedAt().plusSeconds(PASSWORD_RESET_COMPLETION_SECONDS))) {
            throw new BusinessException(ErrorCode.AUTH_EMAIL_NOT_VERIFIED);
        }
        // DB의 이메일 UNIQUE 비교와 별개로 실제 인증 메일을 받은 주소에만 발급 건을 사용한다.
        if (mapper.markUsed(latest.id(), email, now) != 1) {
            throw new BusinessException(ErrorCode.AUTH_EMAIL_NOT_VERIFIED);
        }
    }

    private void checkCooldown(LocalDateTime createdAt, LocalDateTime now) {
        LocalDateTime nextAllowedAt = createdAt.plusSeconds(COOLDOWN_SECONDS);
        if (now.isBefore(nextAllowedAt)) {
            long retryAfter = Duration.between(now, nextAllowedAt).toSeconds();
            throw new BusinessException(ErrorCode.AUTH_EMAIL_COOLDOWN, Map.of("retryAfterSeconds", retryAfter));
        }
    }

    record VerificationResult(long verificationId, ErrorCode error) {

        static VerificationResult failure(ErrorCode error) {
            return new VerificationResult(0, error);
        }
    }
}
