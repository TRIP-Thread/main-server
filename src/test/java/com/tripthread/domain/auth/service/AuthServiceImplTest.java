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
import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import com.tripthread.domain.user.dto.UserEmailAccount;
import com.tripthread.domain.user.service.UserService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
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

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    private static final String EMAIL = "traveler@example.com";

    @Mock
    private UserService userService;

    @Mock
    private EmailVerificationCodeStore codeStore;

    @Mock
    private EmailVerificationMailSender mailSender;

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
        when(codeStore.verify(EMAIL, purpose, hash("012345"))).thenReturn(Optional.empty());
        var response = authService.verifyEmailVerification(EMAIL, purpose, "012345");

        verify(codeStore).verify(EMAIL, purpose, hash("012345"));
        verifyNoInteractions(userService, mailSender);
        assertThat(response.email()).isEqualTo(EMAIL);
        assertThat(response.purpose()).isEqualTo(purpose);
        assertThat(response.verified()).isTrue();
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
        when(codeStore.verify(EMAIL, purpose, hash("012345"))).thenReturn(Optional.of(error));

        assertThatThrownBy(() -> authService.verifyEmailVerification(EMAIL, purpose, "012345"))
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
