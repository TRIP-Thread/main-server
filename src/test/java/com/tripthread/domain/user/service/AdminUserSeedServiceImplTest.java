package com.tripthread.domain.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.user.domain.NewUser;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.mapper.UserMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

@ExtendWith(MockitoExtension.class)
class AdminUserSeedServiceImplTest {
    private static final String EMAIL = "seed@example.org";
    private static final String HASH = "test-encoded-value";
    private static final String NICKNAME = "test nickname";

    @Mock private UserMapper mapper;
    @InjectMocks private AdminUserSeedServiceImpl service;

    @Test
    void skipsActiveAdminBeforeNicknameCheckWithoutUpdatingAnything() {
        existing(UserRole.ADMIN, false);
        assertThat(service.createAdminIfAbsent(EMAIL, HASH, NICKNAME)).isFalse();
        verify(mapper).findAuthAccountByEmailForUpdate(EMAIL);
        verifyNoMoreInteractions(mapper);
    }

    @ParameterizedTest
    @CsvSource({"USER,false,USER", "USER,true,탈퇴", "ADMIN,true,탈퇴"})
    void refusesPromotionAndRestoration(UserRole role, boolean withdrawn, String reason) {
        existing(role, withdrawn);
        assertThatThrownBy(() -> service.createAdminIfAbsent(EMAIL, HASH, NICKNAME))
                .isInstanceOf(BusinessException.class).hasMessageContaining(reason);
        verify(mapper).findAuthAccountByEmailForUpdate(EMAIL);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void rejectsReservedNicknameBeforeInsert() {
        when(mapper.existsByNicknameIncludingWithdrawn(NICKNAME)).thenReturn(true);
        assertThatThrownBy(() -> service.createAdminIfAbsent(EMAIL, HASH, NICKNAME))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.USER_NICKNAME_ALREADY_EXISTS));
        verify(mapper, never()).insertAdmin(any());
    }

    @ParameterizedTest
    @CsvSource({"users.uk_users_email,AUTH_EMAIL_ALREADY_EXISTS", "uk_users_nickname,USER_NICKNAME_ALREADY_EXISTS",
            "unknown,COMMON_INTERNAL_ERROR"})
    void translatesUniqueKeyRaceWithoutLeakingDriverDetails(String key, ErrorCode expected) {
        doThrow(new DuplicateKeyException("Duplicate entry '" + HASH + "' for key '" + key + "'"))
                .when(mapper).insertAdmin(any(NewUser.class));
        assertThatThrownBy(() -> service.createAdminIfAbsent(EMAIL, HASH, NICKNAME))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(expected))
                .hasMessageNotContaining(HASH).hasNoCause();
    }

    private void existing(UserRole role, boolean withdrawn) {
        when(mapper.findAuthAccountByEmailForUpdate(EMAIL)).thenReturn(Optional.of(account(role, withdrawn)));
    }

    @ParameterizedTest
    @CsvSource({"uk_users_email", "uk_users_nickname"})
    void skipsConcurrentAdminRegardlessOfWhichKeyReportsTheCollision(String key) {
        when(mapper.findAuthAccountByEmail(EMAIL)).thenReturn(Optional.of(account(UserRole.ADMIN, false)));
        doThrow(new DuplicateKeyException("Duplicate entry for key '" + key + "'"))
                .when(mapper).insertAdmin(any(NewUser.class));

        assertThat(service.createAdminIfAbsent(EMAIL, HASH, NICKNAME)).isFalse();
    }

    @Test
    void skipsConcurrentAdminThatAlreadyReservedTheNickname() {
        when(mapper.existsByNicknameIncludingWithdrawn(NICKNAME)).thenReturn(true);
        when(mapper.findAuthAccountByEmail(EMAIL)).thenReturn(Optional.of(account(UserRole.ADMIN, false)));

        assertThat(service.createAdminIfAbsent(EMAIL, HASH, NICKNAME)).isFalse();
        verify(mapper, never()).insertAdmin(any());
    }

    @ParameterizedTest
    @CsvSource({"USER,false,USER", "ADMIN,true,탈퇴"})
    void rejectsConcurrentAccountThatIsNotAnActiveAdmin(UserRole role, boolean withdrawn, String reason) {
        when(mapper.findAuthAccountByEmail(EMAIL)).thenReturn(Optional.of(account(role, withdrawn)));
        doThrow(new DuplicateKeyException("Duplicate entry for key 'uk_users_email'"))
                .when(mapper).insertAdmin(any(NewUser.class));

        assertThatThrownBy(() -> service.createAdminIfAbsent(EMAIL, HASH, NICKNAME))
                .isInstanceOf(BusinessException.class).hasMessageContaining(reason);
    }

    private UserAuthAccount account(UserRole role, boolean withdrawn) {
        return new UserAuthAccount(1L, EMAIL, "old-hash", "old-name", null, role, withdrawn);
    }
}
