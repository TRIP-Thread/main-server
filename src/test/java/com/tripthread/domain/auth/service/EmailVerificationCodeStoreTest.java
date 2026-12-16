package com.tripthread.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.auth.domain.EmailVerificationCode;
import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import com.tripthread.domain.auth.mapper.EmailVerificationCodeMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class EmailVerificationCodeStoreTest {

    private static final String EMAIL = "traveler@example.com";
    private static final String HASH = "a".repeat(64);
    private static final String OTHER_HASH = "b".repeat(64);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 15, 10, 0);
    private static final EmailVerificationPurpose PURPOSE = EmailVerificationPurpose.SIGNUP;

    @Mock
    private EmailVerificationCodeMapper mapper;

    @InjectMocks
    private EmailVerificationCodeStore store;

    @ParameterizedTest
    @EnumSource(EmailVerificationPurpose.class)
    void reservesTheFirstCodeForFiveMinutes(EmailVerificationPurpose purpose) {
        when(mapper.findLatestForUpdate(EMAIL, purpose)).thenReturn(Optional.empty());
        when(mapper.currentTime()).thenReturn(NOW);

        store.reserve(EMAIL, purpose, HASH);

        verify(mapper).insert(EMAIL, purpose, HASH, NOW, NOW.plusMinutes(5));
    }

    @Test
    void countsTheMostRecentRecordEvenIfAlreadyUsed() {
        stubLatest(new EmailVerificationCode(3, OTHER_HASH, NOW.plusMinutes(4),
                NOW.minusSeconds(20), NOW.minusSeconds(10), NOW.minusSeconds(59)));
        when(mapper.currentTime()).thenReturn(NOW);

        assertThatThrownBy(() -> store.reserve(EMAIL, PURPOSE, HASH))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTH_EMAIL_COOLDOWN);
                    assertThat(ex.getDetails()).containsEntry("retryAfterSeconds", 1L);
                });
        verify(mapper, never()).insert(any(), any(), any(), any(), any());
    }

    @Test
    void permitsAnotherIssueAtSixtySeconds() {
        stubLatest(new EmailVerificationCode(3, OTHER_HASH, NOW.plusMinutes(4),
                null, null, NOW.minusSeconds(60)));
        when(mapper.currentTime()).thenReturn(NOW);

        store.reserve(EMAIL, PURPOSE, HASH);

        verify(mapper).insert(EMAIL, PURPOSE, HASH, NOW, NOW.plusMinutes(5));
    }

    @Test
    void verifiesOnTheExpiryBoundaryDefinedByTheApi() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW, null, null, NOW.minusMinutes(5)));
        when(mapper.currentTime()).thenReturn(NOW);

        store.verify(EMAIL, PURPOSE, HASH);

        verify(mapper).markVerified(3, NOW);
    }

    @Test
    void rejectsExpiredUnconsumedCode() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW.minusSeconds(1), null, null,
                NOW.minusMinutes(5).minusSeconds(1)));
        when(mapper.currentTime()).thenReturn(NOW);

        assertVerifyError(HASH, ErrorCode.AUTH_EMAIL_CODE_EXPIRED);
        verify(mapper, never()).markVerified(3, NOW);
    }

    @Test
    void rejectsMissingCodeForTheRequestedPurpose() {
        when(mapper.findLatestForUpdate(EMAIL, PURPOSE)).thenReturn(Optional.empty());

        assertVerifyError(HASH, ErrorCode.AUTH_EMAIL_CODE_INVALID);
        verify(mapper).findLatestForUpdate(EMAIL, PURPOSE);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void rejectsACodeThatDoesNotMatchTheLatestIssue() {
        stubLatest(new EmailVerificationCode(3, OTHER_HASH, NOW.plusMinutes(5), null, null, NOW));
        when(mapper.currentTime()).thenReturn(NOW);

        assertVerifyError(HASH, ErrorCode.AUTH_EMAIL_CODE_INVALID);
        verify(mapper, never()).markVerified(3, NOW);
    }

    @Test
    void reportsUsedOnlyForTheMatchingLatestCodeEvenIfExpired() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW.minusMinutes(1),
                NOW.minusMinutes(4), NOW.minusMinutes(3), NOW.minusMinutes(6)));

        assertVerifyError(HASH, ErrorCode.AUTH_EMAIL_CODE_ALREADY_USED);
        assertVerifyError(OTHER_HASH, ErrorCode.AUTH_EMAIL_CODE_INVALID);
        verify(mapper, never()).markVerified(3, NOW);
    }

    @Test
    void keepsOriginalVerificationTimeOnRepeatedSuccessfulVerification() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW.plusMinutes(4),
                NOW.minusSeconds(30), null, NOW.minusMinutes(1)));
        when(mapper.currentTime()).thenReturn(NOW);

        store.verify(EMAIL, PURPOSE, HASH);

        verify(mapper, never()).markVerified(3, NOW);
    }

    private void stubLatest(EmailVerificationCode code) {
        when(mapper.findLatestForUpdate(EMAIL, PURPOSE)).thenReturn(Optional.of(code));
    }

    private void assertVerifyError(String hash, ErrorCode error) {
        assertThatThrownBy(() -> store.verify(EMAIL, PURPOSE, hash))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(error));
    }
}
