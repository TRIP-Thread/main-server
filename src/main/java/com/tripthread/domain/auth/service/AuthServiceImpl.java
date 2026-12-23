package com.tripthread.domain.auth.service;

import com.tripthread.domain.auth.client.EmailVerificationMailSender;
import com.tripthread.domain.auth.dto.AuthSession;
import com.tripthread.domain.auth.dto.request.LoginRequest;
import com.tripthread.domain.auth.dto.request.PasswordResetRequest;
import com.tripthread.domain.auth.dto.request.SignupRequest;
import com.tripthread.domain.auth.dto.response.LoginResponse;
import com.tripthread.domain.auth.dto.response.SendEmailVerificationResponse;
import com.tripthread.domain.auth.dto.response.SignupResponse;
import com.tripthread.domain.auth.dto.response.VerifyEmailVerificationResponse;
import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import com.tripthread.domain.auth.mapper.RefreshTokenMapper;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.dto.UserEmailAccount;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.service.UserService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.JwtTokenProvider;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private static final SecureRandom CODE_RANDOM = new SecureRandom();
    private static final int MAX_RESERVATION_ATTEMPTS = 3;
    private static final int BCRYPT_MAX_BYTES = 72;

    private final UserService userService;
    private final EmailVerificationCodeStore codeStore;
    private final EmailVerificationMailSender mailSender;
    private final JwtTokenProvider jwtTokenProvider;
    private final EmailVerificationToken verificationToken;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenMapper refreshTokenMapper;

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
        var result = codeStore.verify(email, purpose, hashCodeValue(code));
        if (result.error() != null) {
            throw new BusinessException(result.error());
        }
        return new VerifyEmailVerificationResponse(
                email, purpose, true, verificationToken.issue(result.verificationId(), purpose));
    }

    @Override
    @Transactional
    public SignupResponse signup(SignupRequest request) {
        validateNewPassword(request.password(), request.passwordConfirm());
        if (!isEmailAvailable(request.email())) {
            throw new BusinessException(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS);
        }
        if (!isNicknameAvailable(request.nickname())) {
            throw new BusinessException(ErrorCode.USER_NICKNAME_ALREADY_EXISTS);
        }
        long verificationId = verificationToken.requireVerificationId(
                request.verificationToken(), EmailVerificationPurpose.SIGNUP);
        String hash = passwordEncoder.encode(request.password());
        codeStore.consume(request.email(), EmailVerificationPurpose.SIGNUP, verificationId);
        long userId = userService.register(request.email(), hash, request.nickname());
        return new SignupResponse(userId, request.email(), request.nickname(), UserRole.USER);
    }

    @Override
    @Transactional
    public AuthSession login(LoginRequest request) {
        if (exceedsBcryptLimit(request.password())) {
            throw new BusinessException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        }
        UserAuthAccount account = userService.findAuthAccountByEmail(request.email())
                .orElseThrow(() -> new BusinessException(ErrorCode.AUTH_INVALID_CREDENTIALS));
        if (!passwordEncoder.matches(request.password(), account.passwordHash())) {
            throw new BusinessException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        }
        requireActive(account);
        // BCrypt 검사 후 잠금을 잡고, 그사이 비밀번호를 재설정했는지 확인한다.
        UserAuthAccount current = userService.lockAuthAccountById(account.id())
                .filter(locked -> account.passwordHash().equals(locked.passwordHash()))
                .orElseThrow(() -> new BusinessException(ErrorCode.AUTH_INVALID_CREDENTIALS));
        requireActive(current);
        return issueSession(current);
    }

    @Override
    @Transactional(noRollbackFor = WithdrawnRefreshAccountException.class)
    public AuthSession reissue(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new BusinessException(ErrorCode.AUTH_REFRESH_TOKEN_INVALID);
        }
        long userId = jwtTokenProvider.parseRefreshTokenUserId(refreshToken);
        UserAuthAccount account = userService.lockAuthAccountById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.AUTH_REFRESH_TOKEN_INVALID));
        int revoked = refreshTokenMapper.revokeForRotation(userId, jwtTokenProvider.sha256Hex(refreshToken));
        if (revoked != 1) {
            throw new BusinessException(ErrorCode.AUTH_REFRESH_TOKEN_INVALID);
        }
        if (account.withdrawn()) {
            throw new WithdrawnRefreshAccountException();
        }
        return issueSession(account);
    }

    @Override
    @Transactional
    public void logout(long userId, String refreshToken) {
        if (StringUtils.hasText(refreshToken)) {
            refreshTokenMapper.revoke(userId, jwtTokenProvider.sha256Hex(refreshToken));
        }
    }

    @Override
    @Transactional
    public void revokeAllRefreshTokens(long userId) {
        refreshTokenMapper.revokeAllActive(userId);
    }

    @Override
    @Transactional
    public void resetPassword(PasswordResetRequest request) {
        validateNewPassword(request.newPassword(), request.newPasswordConfirm());
        long verificationId = verificationToken.requireVerificationId(
                request.verificationToken(), EmailVerificationPurpose.PASSWORD_RESET);
        String hash = passwordEncoder.encode(request.newPassword());
        UserAuthAccount account = userService.lockAuthAccountByEmail(request.email())
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        requireActive(account);
        codeStore.consume(account.email(), EmailVerificationPurpose.PASSWORD_RESET, verificationId);
        userService.changePassword(account.id(), hash);
        refreshTokenMapper.revokeAllActive(account.id());
    }

    private AuthSession issueSession(UserAuthAccount account) {
        String accessToken = jwtTokenProvider.createAccessToken(account.id(), account.email(), account.role());
        String refreshToken = jwtTokenProvider.createRefreshToken(account.id());
        refreshTokenMapper.insert(
                account.id(), jwtTokenProvider.sha256Hex(refreshToken), jwtTokenProvider.getRefreshExpirationSeconds());
        var user = new LoginResponse.User(
                account.id(), account.email(), account.nickname(), account.profileImageUrl(), account.role());
        return new AuthSession(accessToken, refreshToken, jwtTokenProvider.getAccessExpirationSeconds(), user);
    }

    private void requireActive(UserAuthAccount account) {
        if (account.withdrawn()) {
            throw new BusinessException(ErrorCode.AUTH_WITHDRAWN_USER);
        }
    }

    private void validateNewPassword(String password, String confirmation) {
        if (password.codePointCount(0, password.length()) < 8) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT, "비밀번호는 8자 이상이어야 합니다.");
        }
        if (!password.equals(confirmation)) {
            throw new BusinessException(ErrorCode.AUTH_PASSWORD_MISMATCH);
        }
        if (exceedsBcryptLimit(password)) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT,
                    "비밀번호는 UTF-8 기준 72바이트 이하여야 합니다.");
        }
    }

    private boolean exceedsBcryptLimit(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES;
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

    private static final class WithdrawnRefreshAccountException extends BusinessException {

        private WithdrawnRefreshAccountException() {
            super(ErrorCode.AUTH_WITHDRAWN_USER);
        }
    }
}
