package com.tripthread.domain.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.auth.service.AuthService;
import com.tripthread.domain.feed.service.PostWithdrawalService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.mapper.UserMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.storage.FileStorageService;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(MockitoExtension.class)
class UserAccountServiceImplTest {

    private static final String NEW_URL = "/uploads/profiles/new.png";
    private final MockMultipartFile image = new MockMultipartFile("image", "avatar.png", "image/png", new byte[]{1});

    @Mock private PlatformTransactionManager transactions;
    @Mock private UserMapper users;
    @Mock private FileStorageService storage;
    @Mock private PasswordEncoder passwords;
    @Mock private AuthService auth;
    @Mock private PostWithdrawalService posts;
    @Mock private TripService trips;

    @InjectMocks private UserAccountServiceImpl service;

    @BeforeEach
    void withoutTransactionSynchronization() {
        lenient().when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    }

    @Test
    void sameNicknameSucceedsWithoutDuplicateCheckOrUpdate() {
        lockedAccount(false);
        assertThat(service.updateNickname(7, "나").nickname()).isEqualTo("나");
        verify(users).findAuthAccountByIdForUpdate(7);
        verifyNoMoreInteractions(users);
    }

    @Test
    void translatesUniqueConstraintRaceAfterSuccessfulPrecheck() {
        lockedAccount(false);
        when(users.updateNickname(7, "new")).thenThrow(new DuplicateKeyException("uk_users_nickname"));
        assertError(() -> service.updateNickname(7, "new"), ErrorCode.USER_NICKNAME_ALREADY_EXISTS);
        verify(users).existsOtherByNicknameIncludingWithdrawn(7, "new");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void missingOrWithdrawnAccountCannotWriteEvenWithValidToken(boolean withdrawn) {
        if (withdrawn) {
            lockedAccount(true);
            when(users.findAuthAccountById(7)).thenReturn(account("hash", true));
        }
        assertError(() -> service.updateNickname(7, "new"), ErrorCode.COMMON_UNAUTHORIZED);
        assertError(() -> service.updateProfileImage(7, new MockMultipartFile("image", new byte[]{1})),
                ErrorCode.COMMON_UNAUTHORIZED);
        assertError(() -> service.deleteProfileImage(7), ErrorCode.COMMON_UNAUTHORIZED);
        assertError(() -> service.withdraw(7, "password"), ErrorCode.COMMON_UNAUTHORIZED);
        verifyNoInteractions(passwords, storage, auth, posts, trips);
    }

    @Test
    void storesBeforeLockAndKeepsCommittedFileWithoutSynchronization() {
        prepareUpload();
        lockedAccount(false);
        when(users.updateProfileImage(7, NEW_URL)).thenReturn(1);

        assertThat(service.updateProfileImage(7, image).profileImageUrl()).isEqualTo(NEW_URL);

        var order = inOrder(users, storage, transactions);
        order.verify(users).findAuthAccountById(7);
        order.verify(storage).storeImage(image, "profiles");
        order.verify(transactions).getTransaction(any());
        order.verify(users).findAuthAccountByIdForUpdate(7);
        order.verify(users).updateProfileImage(7, NEW_URL);
        order.verify(transactions).commit(any());
        verifyNoMoreInteractions(storage);
    }

    @Test
    void compensatesOnlyTheNewUploadWhenUpdateAffectsNoRows() {
        prepareUpload();
        lockedAccount(false);
        assertError(() -> service.updateProfileImage(7, image), ErrorCode.COMMON_INTERNAL_ERROR);
        verify(users).updateProfileImage(7, NEW_URL);
        verifyCompensation();
    }

    @Test
    void compensatesIfAccountWasWithdrawnDuringUpload() {
        prepareUpload();
        lockedAccount(true);
        assertError(() -> service.updateProfileImage(7, image), ErrorCode.COMMON_UNAUTHORIZED);
        verify(users, never()).updateProfileImage(7, NEW_URL);
        verifyCompensation();
    }

    @Test
    void compensatesEvenWhenTransactionCannotStart() {
        prepareUpload();
        when(transactions.getTransaction(any())).thenThrow(new CannotCreateTransactionException("test"));
        assertThatThrownBy(() -> service.updateProfileImage(7, image))
                .isInstanceOf(CannotCreateTransactionException.class);
        verifyCompensation();
    }

    @Test
    void compensatesOnCommitFailureWithoutSynchronization() {
        prepareUpload();
        lockedAccount(false);
        when(users.updateProfileImage(7, NEW_URL)).thenReturn(1);
        doThrow(new TransactionSystemException("test")).when(transactions).commit(any());
        assertThatThrownBy(() -> service.updateProfileImage(7, image)).isInstanceOf(TransactionSystemException.class);
        verifyCompensation();
    }

    @Test
    void deletingDefaultImageIsIdempotent() {
        lockedAccount(false);
        assertThat(service.deleteProfileImage(7).profileImageUrl()).isNull();
        verify(users).findAuthAccountByIdForUpdate(7);
        verifyNoMoreInteractions(users);
        verifyNoInteractions(storage);
    }

    @Test
    void rejectsPasswordsOverBcryptByteLimitBeforeComparison() {
        when(users.findAuthAccountById(7)).thenReturn(account("hash", false));
        assertError(() -> service.withdraw(7, "한".repeat(24) + "x"), ErrorCode.USER_INVALID_CURRENT_PASSWORD);
        verifyNoInteractions(passwords, auth, posts, trips, transactions);
    }

    @Test
    void stopsWhenLockedAccountCannotBeDeleted() {
        verifiedPassword();
        lockedAccount(false);
        assertError(() -> service.withdraw(7, "password"), ErrorCode.COMMON_INTERNAL_ERROR);
        verify(trips).leaveAllTripsOnWithdraw(7L);
        verify(transactions).rollback(any());
        verifyNoInteractions(auth, posts);
    }

    @Test
    void changedPasswordAfterVerificationRollsBackDeparture() {
        verifiedPassword();
        when(users.findAuthAccountByIdForUpdate(7)).thenReturn(account("changed", false));
        assertError(() -> service.withdraw(7, "password"), ErrorCode.USER_INVALID_CURRENT_PASSWORD);
        verify(trips).leaveAllTripsOnWithdraw(7L);
        verify(transactions).rollback(any());
        verify(users, never()).softDelete(7);
        verifyNoInteractions(auth, posts);
    }

    @Test
    void verifiesPasswordBeforeTransactionAndLocksTripsBeforeAccount() {
        verifiedPassword();
        lockedAccount(false);
        when(users.softDelete(7)).thenReturn(1);

        service.withdraw(7, "password");

        var order = inOrder(users, passwords, auth, posts, trips, transactions);
        order.verify(users).findAuthAccountById(7);
        order.verify(passwords).matches("password", "hash");
        order.verify(transactions).getTransaction(any());
        order.verify(trips).leaveAllTripsOnWithdraw(7L);
        order.verify(users).findAuthAccountByIdForUpdate(7);
        order.verify(users).softDelete(7);
        order.verify(auth).revokeAllRefreshTokens(7);
        order.verify(posts).deletePostsOnWithdraw(7);
        order.verify(transactions).commit(any());
        verifyNoInteractions(storage);
    }

    private void prepareUpload() {
        when(users.findAuthAccountById(7)).thenReturn(account("hash", false));
        when(storage.storeImage(image, "profiles")).thenReturn(NEW_URL);
    }

    private void verifyCompensation() {
        verify(storage).storeImage(image, "profiles");
        verify(storage).deleteQuietly(NEW_URL);
        verifyNoMoreInteractions(storage);
    }

    private void verifiedPassword() {
        when(users.findAuthAccountById(7)).thenReturn(account("hash", false));
        when(passwords.matches("password", "hash")).thenReturn(true);
    }

    private void lockedAccount(boolean withdrawn) {
        when(users.findAuthAccountByIdForUpdate(7)).thenReturn(account("hash", withdrawn));
    }

    private Optional<UserAuthAccount> account(String hash, boolean withdrawn) {
        return Optional.of(new UserAuthAccount(7, "me@example.test", hash, "나", null, UserRole.USER, withdrawn));
    }

    private void assertError(ThrowingCallable action, ErrorCode code) {
        assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }
}
