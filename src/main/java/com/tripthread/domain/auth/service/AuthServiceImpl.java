package com.tripthread.domain.auth.service;

import com.tripthread.domain.auth.client.EmailVerificationMailSender;
import com.tripthread.domain.auth.dto.response.SendEmailVerificationResponse;
import com.tripthread.domain.auth.dto.response.VerifyEmailVerificationResponse;
import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import com.tripthread.domain.user.dto.UserEmailAccount;
import com.tripthread.domain.user.service.UserService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private static final SecureRandom CODE_RANDOM = new SecureRandom();
    private static final int MAX_RESERVATION_ATTEMPTS = 3;

    private final UserService userService;
    private final EmailVerificationCodeStore codeStore;
    private final EmailVerificationMailSender mailSender;

    @Override
    public boolean isEmailAvailable(String email) {
        return !userService.existsByEmailIncludingWithdrawn(email);
    }

    @Override
    public boolean isNicknameAvailable(String nickname) {
        return !userService.existsByNicknameIncludingWithdrawn(nickname);
    }

    @Override
    public SendEmailVerificationResponse sendEmailVerification(String email, EmailVerificationPurpose purpose) {
        String recipient = resolveRecipient(email, purpose);
        String code = String.format(Locale.ROOT, "%06d", CODE_RANDOM.nextInt(1_000_000));
        reserveCode(recipient, purpose, hashCodeValue(code));
        mailSender.send(recipient, purpose, code);
        return new SendEmailVerificationResponse(
                email, purpose, EmailVerificationCodeStore.EXPIRES_IN_SECONDS, EmailVerificationCodeStore.COOLDOWN_SECONDS);
    }

    @Override
    public VerifyEmailVerificationResponse verifyEmailVerification(
            String email, EmailVerificationPurpose purpose, String code
    ) {
        var error = codeStore.verify(email, purpose, hashCodeValue(code));
        if (error.isPresent()) {
            throw new BusinessException(error.get());
        }
        return new VerifyEmailVerificationResponse(email, purpose, true);
    }

    private String resolveRecipient(String email, EmailVerificationPurpose purpose) {
        if (purpose == EmailVerificationPurpose.SIGNUP) {
            if (!isEmailAvailable(email)) {
                throw new BusinessException(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS);
            }
            return email;
        }

        UserEmailAccount account = userService.findEmailAccountIncludingWithdrawn(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if (account.withdrawn()) {
            throw new BusinessException(ErrorCode.AUTH_WITHDRAWN_USER);
        }
        return account.email();
    }

    private void reserveCode(String email, EmailVerificationPurpose purpose, String codeHash) {
        for (int attempt = 1; ; attempt++) {
            try {
                codeStore.reserve(email, purpose, codeHash);
                return;
            } catch (PessimisticLockingFailureException ex) {
                // 이력이 없는 구간에서 동시 발급이 교착되면 롤백 후 최신 이력을 다시 읽는다.
                if (attempt == MAX_RESERVATION_ATTEMPTS) {
                    throw internalError(ex);
                }
            }
        }
    }

    private String hashCodeValue(String code) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw internalError(ex);
        }
    }

    private BusinessException internalError(Exception cause) {
        BusinessException error = new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
        error.initCause(cause);
        return error;
    }
}
