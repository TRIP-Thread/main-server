package com.tripthread.domain.auth.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

@ExtendWith(MockitoExtension.class)
class EmailVerificationMailSenderTest {

    @Mock
    private JavaMailSender mailSender;

    @ParameterizedTest
    @CsvSource({"SIGNUP,회원가입", "PASSWORD_RESET,비밀번호 재설정"})
    void sendsTheCodeToTheCorrectRecipient(EmailVerificationPurpose purpose, String action) {
        var sender = new EmailVerificationMailSender(mailSender, "no-reply@example.com");

        sender.send("traveler@example.com", purpose, "012345");

        var captured = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captured.capture());
        assertThat(captured.getValue().getFrom()).isEqualTo("no-reply@example.com");
        assertThat(captured.getValue().getTo()).containsExactly("traveler@example.com");
        assertThat(captured.getValue().getSubject()).contains(action);
        assertThat(captured.getValue().getText()).contains("012345");
    }

    @Test
    void mapsSmtpFailureWithoutExposingTheCode() {
        var sender = new EmailVerificationMailSender(mailSender, "no-reply@example.com");
        doThrow(new MailSendException("message with code 012345"))
                .when(mailSender).send(any(SimpleMailMessage.class));

        assertThatThrownBy(() -> sender.send("traveler@example.com", EmailVerificationPurpose.SIGNUP, "012345"))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTH_EMAIL_SEND_FAILED);
                    assertThat(ex.getMessage()).doesNotContain("012345");
                    assertThat(ex.getCause()).isNull();
                });
    }
}
