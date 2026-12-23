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
import org.junit.jupiter.params.provider.CsvSource;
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
                NOW.minusSeconds(20), NOW.minusSeconds(10), NOW.minusSeconds(59), 0));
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
                null, null, NOW.minusSeconds(60), 5));
        when(mapper.currentTime()).thenReturn(NOW);

        store.reserve(EMAIL, PURPOSE, HASH);

        verify(mapper).insert(EMAIL, PURPOSE, HASH, NOW, NOW.plusMinutes(5));
    }

    @Test
    void verifiesOnTheExpiryBoundaryDefinedByTheApi() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW, null, null, NOW.minusMinutes(5), 4));
        when(mapper.currentTime()).thenReturn(NOW);

        assertThat(store.verify(EMAIL, PURPOSE, HASH).verificationId()).isEqualTo(3);

        verify(mapper).markVerified(3, NOW);
        verify(mapper, never()).incrementFailedAttempts(3);
    }

    @Test
    void rejectsExpiredUnconsumedCode() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW.minusSeconds(1), null, null,
                NOW.minusMinutes(5).minusSeconds(1), 2));
        when(mapper.currentTime()).thenReturn(NOW);

        assertVerifyError(HASH, ErrorCode.AUTH_EMAIL_CODE_EXPIRED);
        verify(mapper, never()).incrementFailedAttempts(3);
        verify(mapper, never()).markVerified(3, NOW);
    }

    @Test
    void rejectsMissingCodeForTheRequestedPurpose() {
        when(mapper.findLatestForUpdate(EMAIL, PURPOSE)).thenReturn(Optional.empty());

        assertVerifyError(HASH, ErrorCode.AUTH_EMAIL_CODE_INVALID);
        verify(mapper).findLatestForUpdate(EMAIL, PURPOSE);
        verifyNoMoreInteractions(mapper);
    }

    @ParameterizedTest
    @CsvSource({
            "0,AUTH_EMAIL_CODE_INVALID",
            "3,AUTH_EMAIL_CODE_INVALID",
            "4,AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED"
    })
    void recordsEachMismatchAndBlocksOnTheFifth(int failures, ErrorCode expected) {
        stubLatest(new EmailVerificationCode(3, OTHER_HASH, NOW.plusMinutes(5), null, null, NOW, failures));
        when(mapper.currentTime()).thenReturn(NOW);
        when(mapper.incrementFailedAttempts(3)).thenReturn(1);

        assertVerifyError(HASH, expected);
        verify(mapper).incrementFailedAttempts(3);
        verify(mapper, never()).markVerified(3, NOW);
    }

    @ParameterizedTest
    @EnumSource(EmailVerificationPurpose.class)
    void blocksAllFurtherAttemptsUntilReissue(EmailVerificationPurpose purpose) {
        var locked = new EmailVerificationCode(3, HASH, NOW.plusMinutes(5), null, null, NOW, 5);
        when(mapper.findLatestForUpdate(EMAIL, purpose)).thenReturn(Optional.of(locked));

        assertThat(store.verify(EMAIL, purpose, HASH).error()).isEqualTo(ErrorCode.AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED);
        assertThat(store.verify(EMAIL, purpose, OTHER_HASH).error()).isEqualTo(ErrorCode.AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED);
        verify(mapper, never()).incrementFailedAttempts(3);
        verify(mapper, never()).markVerified(3, NOW);
    }

    @Test
    void keepsBlockedCodeLockedAfterExpiry() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW.minusMinutes(1), null, null, NOW.minusMinutes(6), 5));

        assertVerifyError(HASH, ErrorCode.AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED);

        verify(mapper).findLatestForUpdate(EMAIL, PURPOSE);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void blocksOnFifthMismatchWithoutOverwritingPriorVerification() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW.plusMinutes(4),
                NOW.minusSeconds(30), null, NOW.minusMinutes(1), 4));
        when(mapper.currentTime()).thenReturn(NOW);
        when(mapper.incrementFailedAttempts(3)).thenReturn(1);

        assertVerifyError(OTHER_HASH, ErrorCode.AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED);

        verify(mapper).findLatestForUpdate(EMAIL, PURPOSE);
        verify(mapper).currentTime();
        verify(mapper).incrementFailedAttempts(3);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void reportsAnInternalErrorWhenTheCounterCannotBePersisted() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW.plusMinutes(5), null, null, NOW, 0));
        when(mapper.currentTime()).thenReturn(NOW);
        when(mapper.incrementFailedAttempts(3)).thenReturn(0);

        assertThatThrownBy(() -> store.verify(EMAIL, PURPOSE, OTHER_HASH))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_INTERNAL_ERROR));
    }

    @Test
    void reportsUsedOnlyForTheMatchingLatestCodeEvenIfExpired() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW.minusMinutes(1),
                NOW.minusMinutes(4), NOW.minusMinutes(3), NOW.minusMinutes(6), 2));

        assertVerifyError(HASH, ErrorCode.AUTH_EMAIL_CODE_ALREADY_USED);
        assertVerifyError(OTHER_HASH, ErrorCode.AUTH_EMAIL_CODE_INVALID);
        verify(mapper, never()).incrementFailedAttempts(3);
        verify(mapper, never()).markVerified(3, NOW);
    }

    @Test
    void keepsOriginalVerificationTimeOnRepeatedSuccessfulVerification() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW.plusMinutes(4),
                NOW.minusSeconds(30), null, NOW.minusMinutes(1), 1));
        when(mapper.currentTime()).thenReturn(NOW);

        assertThat(store.verify(EMAIL, PURPOSE, HASH).verificationId()).isEqualTo(3);

        verify(mapper, never()).markVerified(3, NOW);
    }

    @Test
    void consumesSignupAfterCodeExpiryEvenIfVerificationAttemptsWereLaterBlocked() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW.minusDays(1),
                NOW.minusDays(1).minusMinutes(1), null, NOW.minusDays(1).minusMinutes(5), 5));
        when(mapper.currentTime()).thenReturn(NOW);
        when(mapper.markUsed(3, EMAIL, NOW)).thenReturn(1);

        store.consume(EMAIL, PURPOSE, 3);

        verify(mapper).markUsed(3, EMAIL, NOW);
    }

    @Test
    void cannotConsumeAReplacedProofOrAUsedVerification() {
        stubLatest(new EmailVerificationCode(3, HASH, NOW.plusMinutes(1), NOW.minusMinutes(1),
                null, NOW.minusMinutes(4), 0));
        assertCannotConsume(PURPOSE, 2);

        stubLatest(new EmailVerificationCode(3, HASH, NOW.plusMinutes(1), NOW.minusMinutes(1),
                NOW, NOW.minusMinutes(4), 0));
        assertCannotConsume(PURPOSE, 3);
        verify(mapper, never()).markUsed(3, EMAIL, NOW);
    }

    @Test
    void rejectsResetAtFiveMinutesAfterFirstVerification() {
        var purpose = EmailVerificationPurpose.PASSWORD_RESET;
        var code = new EmailVerificationCode(3, HASH, NOW.minusMinutes(1),
                NOW.minusMinutes(5), null, NOW.minusMinutes(6), 0);
        when(mapper.findLatestForUpdate(EMAIL, purpose)).thenReturn(Optional.of(code));
        when(mapper.currentTime()).thenReturn(NOW);

        assertCannotConsume(purpose, 3);
        verify(mapper, never()).markUsed(3, EMAIL, NOW);
    }

    private void assertCannotConsume(EmailVerificationPurpose purpose, long id) {
        assertThatThrownBy(() -> store.consume(EMAIL, purpose, id))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTH_EMAIL_NOT_VERIFIED));
    }

    private void stubLatest(EmailVerificationCode code) {
        when(mapper.findLatestForUpdate(EMAIL, PURPOSE)).thenReturn(Optional.of(code));
    }

    private void assertVerifyError(String hash, ErrorCode error) {
        assertThat(store.verify(EMAIL, PURPOSE, hash).error()).isEqualTo(error);
    }
}
