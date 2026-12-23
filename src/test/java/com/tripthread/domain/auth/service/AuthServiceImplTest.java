package com.tripthread.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.auth.client.EmailVerificationMailSender;
import com.tripthread.domain.auth.dto.request.LoginRequest;
import com.tripthread.domain.auth.dto.request.PasswordResetRequest;
import com.tripthread.domain.auth.dto.request.SignupRequest;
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
import java.util.HexFormat;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    private static final String EMAIL = "traveler@example.com";
    private static final String PASSWORD = "travel password";
    private static final String NICKNAME = "제주 러버";
    private static final String VERIFICATION_TOKEN = "verification-proof";

    @Mock
    private UserService userService;

    @Mock
    private EmailVerificationCodeStore codeStore;

    @Mock
    private EmailVerificationMailSender mailSender;

    @Mock
    private EmailVerificationToken verificationToken;

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private RefreshTokenMapper refreshTokenMapper;

    @InjectMocks
    private AuthServiceImpl authService;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void emailIsAvailableOnlyWhenNoAccountUsesIt(boolean exists) {
        String email = "Traveler@example.com";
        when(userService.existsByEmailIncludingWithdrawn(email)).thenReturn(exists);

        assertThat(authService.isEmailAvailable(email)).isEqualTo(!exists);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void nicknameIsAvailableOnlyWhenNoAccountUsesIt(boolean exists) {
        String nickname = "제주 러버";
        when(userService.existsByNicknameIncludingWithdrawn(nickname)).thenReturn(exists);

        assertThat(authService.isNicknameAvailable(nickname)).isEqualTo(!exists);
    }

    @ParameterizedTest
    @EnumSource(EmailVerificationPurpose.class)
    void reservesOnlyTheHashAndSendsToTheResolvedRecipient(EmailVerificationPurpose purpose) throws Exception {
        String recipient = EMAIL;
        if (purpose == EmailVerificationPurpose.PASSWORD_RESET) {
            recipient = "Traveler@example.com";
            when(userService.findEmailAccountIncludingWithdrawn(EMAIL))
                    .thenReturn(Optional.of(new UserEmailAccount(recipient, false)));
        }

        var response = authService.sendEmailVerification(EMAIL, purpose);

        var order = inOrder(codeStore, mailSender);
        ArgumentCaptor<String> storedHash = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> sentCode = ArgumentCaptor.forClass(String.class);
        order.verify(codeStore).reserve(eq(recipient), eq(purpose), storedHash.capture());
        order.verify(mailSender).send(eq(recipient), eq(purpose), sentCode.capture());
        assertThat(sentCode.getValue()).matches("[0-9]{6}");
        assertThat(storedHash.getValue()).isEqualTo(hash(sentCode.getValue()));
        assertThat(response.email()).isEqualTo(EMAIL);
        assertThat(response.purpose()).isEqualTo(purpose);
        assertThat(response.expiresInSeconds()).isEqualTo(300);
        assertThat(response.cooldownSeconds()).isEqualTo(60);
    }

    @Test
    void blocksSignupIfEmailExistsIncludingWithdrawnAccounts() {
        when(userService.existsByEmailIncludingWithdrawn(EMAIL)).thenReturn(true);

        assertSendError(EmailVerificationPurpose.SIGNUP, ErrorCode.AUTH_EMAIL_ALREADY_EXISTS);
        verifyNoInteractions(codeStore, mailSender);
    }

    @Test
    void blocksPasswordResetForMissingAccount() {
        when(userService.findEmailAccountIncludingWithdrawn(EMAIL)).thenReturn(Optional.empty());

        assertSendError(EmailVerificationPurpose.PASSWORD_RESET, ErrorCode.USER_NOT_FOUND);
        verifyNoInteractions(codeStore, mailSender);
    }

    @Test
    void blocksPasswordResetForWithdrawnAccount() {
        when(userService.findEmailAccountIncludingWithdrawn(EMAIL))
                .thenReturn(Optional.of(new UserEmailAccount(EMAIL, true)));

        assertSendError(EmailVerificationPurpose.PASSWORD_RESET, ErrorCode.AUTH_WITHDRAWN_USER);
        verifyNoInteractions(codeStore, mailSender);
    }

    @Test
    void doesNotSendAnotherMailDuringCooldownAfterSmtpFailure() {
        var purpose = EmailVerificationPurpose.SIGNUP;
        doThrow(new BusinessException(ErrorCode.AUTH_EMAIL_SEND_FAILED))
                .when(mailSender).send(eq(EMAIL), eq(purpose), anyString());
        doNothing().doThrow(new BusinessException(ErrorCode.AUTH_EMAIL_COOLDOWN))
                .when(codeStore).reserve(eq(EMAIL), eq(purpose), anyString());

        assertSendError(purpose, ErrorCode.AUTH_EMAIL_SEND_FAILED);
        assertSendError(purpose, ErrorCode.AUTH_EMAIL_COOLDOWN);
        verify(mailSender, times(1)).send(eq(EMAIL), eq(purpose), anyString());
    }

    @Test
    void retriesReservationWithoutRetryingSmtp() {
        var purpose = EmailVerificationPurpose.SIGNUP;
        doThrow(new PessimisticLockingFailureException("concurrent insert"))
                .doNothing().when(codeStore).reserve(eq(EMAIL), eq(purpose), anyString());

        authService.sendEmailVerification(EMAIL, purpose);

        verify(codeStore, times(2)).reserve(eq(EMAIL), eq(purpose), anyString());
        verify(mailSender, times(1)).send(eq(EMAIL), eq(purpose), anyString());
    }

    @ParameterizedTest
    @EnumSource(EmailVerificationPurpose.class)
    void verifiesTheHashWithTheRequestedPurpose(EmailVerificationPurpose purpose) throws Exception {
        when(codeStore.verify(EMAIL, purpose, hash("012345")))
                .thenReturn(new EmailVerificationCodeStore.VerificationResult(15L, null));
        when(verificationToken.issue(15L, purpose)).thenReturn("verification-proof");
        var response = authService.verifyEmailVerification(EMAIL, purpose, "012345");

        verify(codeStore).verify(EMAIL, purpose, hash("012345"));
        verifyNoInteractions(userService, mailSender);
        assertThat(response.email()).isEqualTo(EMAIL);
        assertThat(response.purpose()).isEqualTo(purpose);
        assertThat(response.verified()).isTrue();
        assertThat(response.verificationToken()).isEqualTo("verification-proof");
    }

    @Test
    void reportsReservationFailureAfterThreeAttemptsAndKeepsTheCause() {
        var purpose = EmailVerificationPurpose.SIGNUP;
        var cause = new PessimisticLockingFailureException("concurrent insert");
        doThrow(cause).when(codeStore).reserve(eq(EMAIL), eq(purpose), anyString());

        assertThatThrownBy(() -> authService.sendEmailVerification(EMAIL, purpose))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_INTERNAL_ERROR);
                    assertThat(ex.getCause()).isSameAs(cause);
                });
        verify(codeStore, times(3)).reserve(eq(EMAIL), eq(purpose), anyString());
        verifyNoInteractions(mailSender);
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"AUTH_EMAIL_CODE_INVALID", "AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED"})
    void propagatesTheCommittedVerificationOutcome(ErrorCode error) throws Exception {
        var purpose = EmailVerificationPurpose.PASSWORD_RESET;
        when(codeStore.verify(EMAIL, purpose, hash("012345")))
                .thenReturn(EmailVerificationCodeStore.VerificationResult.failure(error));

        assertThatThrownBy(() -> authService.verifyEmailVerification(EMAIL, purpose, "012345"))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(error));
        verifyNoInteractions(verificationToken);
    }

    @Test
    void createsAUserOnlyAfterConsumingTheSignupVerification() {
        var purpose = EmailVerificationPurpose.SIGNUP;
        when(verificationToken.requireVerificationId(VERIFICATION_TOKEN, purpose)).thenReturn(15L);
        when(passwordEncoder.encode(PASSWORD)).thenReturn("password-hash");
        when(userService.register(EMAIL, "password-hash", NICKNAME)).thenReturn(31L);

        var response = authService.signup(new SignupRequest(EMAIL, PASSWORD, PASSWORD, NICKNAME, VERIFICATION_TOKEN));

        assertThat(response.userId()).isEqualTo(31L);
        assertThat(response.role()).isEqualTo(UserRole.USER);
        var ordered = inOrder(codeStore, userService);
        ordered.verify(codeStore).consume(EMAIL, purpose, 15L);
        ordered.verify(userService).register(EMAIL, "password-hash", NICKNAME);
    }

    @Test
    void rejectsNewPasswordOutsideTheBcryptByteLimit() {
        String tooLong = "가".repeat(25);

        assertAuthError(ErrorCode.COMMON_INVALID_INPUT, () -> authService.signup(
                new SignupRequest(EMAIL, tooLong, tooLong, NICKNAME, VERIFICATION_TOKEN)));
        assertAuthError(ErrorCode.COMMON_INVALID_INPUT, () -> authService.resetPassword(
                new PasswordResetRequest(EMAIL, tooLong, tooLong, VERIFICATION_TOKEN)));
        verifyNoInteractions(codeStore, passwordEncoder);
    }

    @Test
    void countsSupplementaryUnicodeCharactersOnceForThePasswordMinimum() {
        String tooShort = "😀".repeat(7);

        assertAuthError(ErrorCode.COMMON_INVALID_INPUT, () -> authService.signup(
                new SignupRequest(EMAIL, tooShort, tooShort, NICKNAME, VERIFICATION_TOKEN)));
        verifyNoInteractions(codeStore, passwordEncoder);
    }

    @Test
    void rejectsMismatchedPasswordConfirmation() {
        assertAuthError(ErrorCode.AUTH_PASSWORD_MISMATCH, () -> authService.resetPassword(
                new PasswordResetRequest(EMAIL, PASSWORD, "different", VERIFICATION_TOKEN)));
        verifyNoInteractions(codeStore, passwordEncoder);
    }

    @Test
    void returnsTheLoginUserAndPersistsOnlyTheRefreshHash() {
        when(userService.findAuthAccountByEmail(EMAIL)).thenReturn(Optional.of(account(false)));
        when(passwordEncoder.matches(PASSWORD, "password-hash")).thenReturn(true);
        when(userService.lockAuthAccountById(31L)).thenReturn(Optional.of(account(false)));
        stubSession();

        var session = authService.login(new LoginRequest(EMAIL, PASSWORD));

        assertThat(session.user().role()).isEqualTo(UserRole.ADMIN);
        assertThat(session.accessToken()).isEqualTo("access");
        assertThat(session.refreshToken()).isEqualTo("new-refresh");
        var ordered = inOrder(userService, passwordEncoder, refreshTokenMapper);
        ordered.verify(userService).findAuthAccountByEmail(EMAIL);
        ordered.verify(passwordEncoder).matches(PASSWORD, "password-hash");
        ordered.verify(userService).lockAuthAccountById(31L);
        ordered.verify(refreshTokenMapper).insert(31L, "new-refresh-hash", 1209600);
    }

    @Test
    void rejectsIncorrectCredentialsWithoutLockingTheAccount() {
        when(userService.findAuthAccountByEmail(EMAIL)).thenReturn(Optional.of(account(false)));

        assertAuthError(ErrorCode.AUTH_INVALID_CREDENTIALS, () -> authService.login(new LoginRequest(EMAIL, "wrong")));
        verify(userService, times(0)).lockAuthAccountById(31L);
        verifyNoInteractions(refreshTokenMapper);
    }

    @Test
    void rejectsWithdrawnAccountLogin() {
        when(userService.findAuthAccountByEmail(EMAIL)).thenReturn(Optional.of(account(true)));
        when(passwordEncoder.matches(PASSWORD, "password-hash")).thenReturn(true);

        assertAuthError(ErrorCode.AUTH_WITHDRAWN_USER, () -> authService.login(new LoginRequest(EMAIL, PASSWORD)));
        verifyNoInteractions(refreshTokenMapper);
    }

    @Test
    void rejectsLoginIfPasswordHashChangedBeforeLockingTheAccount() {
        when(userService.findAuthAccountByEmail(EMAIL)).thenReturn(Optional.of(account(false)));
        when(passwordEncoder.matches(PASSWORD, "password-hash")).thenReturn(true);
        when(userService.lockAuthAccountById(31L)).thenReturn(Optional.of(
                new UserAuthAccount(31L, EMAIL, "new-hash", NICKNAME, null, UserRole.ADMIN, false)));

        assertAuthError(ErrorCode.AUTH_INVALID_CREDENTIALS, () -> authService.login(new LoginRequest(EMAIL, PASSWORD)));
        verifyNoInteractions(refreshTokenMapper);
    }

    @Test
    void rejectsLoginIfTheAccountWasWithdrawnBeforeLocking() {
        when(userService.findAuthAccountByEmail(EMAIL)).thenReturn(Optional.of(account(false)));
        when(passwordEncoder.matches(PASSWORD, "password-hash")).thenReturn(true);
        when(userService.lockAuthAccountById(31L)).thenReturn(Optional.of(account(true)));

        assertAuthError(ErrorCode.AUTH_WITHDRAWN_USER, () -> authService.login(new LoginRequest(EMAIL, PASSWORD)));
        verifyNoInteractions(refreshTokenMapper);
    }

    @Test
    void rotatesOnlyTheRequestingUsersActiveRefreshToken() {
        stubOldRefresh(false);
        when(refreshTokenMapper.revokeForRotation(31L, "old-refresh-hash")).thenReturn(1);
        stubSession();

        assertThat(authService.reissue("old-refresh").refreshToken()).isEqualTo("new-refresh");

        var ordered = inOrder(userService, refreshTokenMapper);
        ordered.verify(userService).lockAuthAccountById(31L);
        ordered.verify(refreshTokenMapper).revokeForRotation(31L, "old-refresh-hash");
        ordered.verify(refreshTokenMapper).insert(31L, "new-refresh-hash", 1209600);
    }

    @Test
    void rejectsMissingAndPreviouslyRotatedRefreshTokens() {
        assertAuthError(ErrorCode.AUTH_REFRESH_TOKEN_INVALID, () -> authService.reissue(null));
        stubOldRefresh(false);
        assertAuthError(ErrorCode.AUTH_REFRESH_TOKEN_INVALID, () -> authService.reissue("old-refresh"));
        verify(refreshTokenMapper).revokeForRotation(31L, "old-refresh-hash");
        verify(jwtTokenProvider, times(0)).createRefreshToken(31L);
    }

    @Test
    void revokesAnExistingRefreshTokenForAWithdrawnAccount() {
        stubOldRefresh(true);
        when(refreshTokenMapper.revokeForRotation(31L, "old-refresh-hash")).thenReturn(1);

        assertAuthError(ErrorCode.AUTH_WITHDRAWN_USER, () -> authService.reissue("old-refresh"));

        verify(refreshTokenMapper).revokeForRotation(31L, "old-refresh-hash");
        verify(jwtTokenProvider, times(0)).createRefreshToken(31L);
    }

    @Test
    void logoutWithCookieScopesRevocationToTheAuthenticatedUser() {
        when(jwtTokenProvider.sha256Hex("old-refresh")).thenReturn("old-refresh-hash");
        authService.logout(42L, null);
        verifyNoInteractions(refreshTokenMapper);

        authService.logout(42L, "old-refresh");

        verify(refreshTokenMapper).revoke(42L, "old-refresh-hash");
    }

    @Test
    void resetsThePasswordAndRevokesTheUsersActiveRefreshTokens() {
        var purpose = EmailVerificationPurpose.PASSWORD_RESET;
        when(verificationToken.requireVerificationId(VERIFICATION_TOKEN, purpose)).thenReturn(15L);
        String atLimit = "가".repeat(24);
        when(passwordEncoder.encode(atLimit)).thenReturn("new-hash");
        when(userService.lockAuthAccountByEmail("TRAVELER@example.com")).thenReturn(Optional.of(account(false)));

        authService.resetPassword(new PasswordResetRequest("TRAVELER@example.com", atLimit, atLimit, VERIFICATION_TOKEN));

        var ordered = inOrder(userService, codeStore, refreshTokenMapper);
        ordered.verify(userService).lockAuthAccountByEmail("TRAVELER@example.com");
        ordered.verify(codeStore).consume(EMAIL, purpose, 15L);
        ordered.verify(userService).changePassword(31L, "new-hash");
        ordered.verify(refreshTokenMapper).revokeAllActive(31L);
    }

    private void stubOldRefresh(boolean withdrawn) {
        when(jwtTokenProvider.parseRefreshTokenUserId("old-refresh")).thenReturn(31L);
        when(jwtTokenProvider.sha256Hex("old-refresh")).thenReturn("old-refresh-hash");
        when(userService.lockAuthAccountById(31L)).thenReturn(Optional.of(account(withdrawn)));
    }

    private void stubSession() {
        when(jwtTokenProvider.createAccessToken(31L, EMAIL, UserRole.ADMIN)).thenReturn("access");
        when(jwtTokenProvider.createRefreshToken(31L)).thenReturn("new-refresh");
        when(jwtTokenProvider.sha256Hex("new-refresh")).thenReturn("new-refresh-hash");
        when(jwtTokenProvider.getRefreshExpirationSeconds()).thenReturn(1209600L);
    }

    private UserAuthAccount account(boolean withdrawn) {
        return new UserAuthAccount(31L, EMAIL, "password-hash", NICKNAME, null, UserRole.ADMIN, withdrawn);
    }

    private void assertAuthError(ErrorCode error, Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(error));
    }

    private void assertSendError(EmailVerificationPurpose purpose, ErrorCode error) {
        assertThatThrownBy(() -> authService.sendEmailVerification(EMAIL, purpose))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(error));
    }

    private String hash(String code) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(code.getBytes(StandardCharsets.US_ASCII)));
    }
}
