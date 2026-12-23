package com.tripthread.domain.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.tripthread.domain.user.dto.UserEmailAccount;
import com.tripthread.domain.user.mapper.UserMapper;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    @Mock
    private UserMapper userMapper;

    @InjectMocks
    private UserServiceImpl userService;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void findsEmailAcrossAllAccounts(boolean exists) {
        String email = "Traveler@example.com";
        when(userMapper.existsByEmailIncludingWithdrawn(email)).thenReturn(exists);

        assertThat(userService.existsByEmailIncludingWithdrawn(email)).isEqualTo(exists);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void findsNicknameAcrossAllAccounts(boolean exists) {
        String nickname = "제주 러버";
        when(userMapper.existsByNicknameIncludingWithdrawn(nickname)).thenReturn(exists);

        assertThat(userService.existsByNicknameIncludingWithdrawn(nickname)).isEqualTo(exists);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void returnsRegisteredAddressAndWithdrawalState(boolean withdrawn) {
        String query = "traveler@example.com";
        var account = new UserEmailAccount("Traveler@example.com", withdrawn);
        when(userMapper.findEmailAccountIncludingWithdrawn(query)).thenReturn(Optional.of(account));

        assertThat(userService.findEmailAccountIncludingWithdrawn(query)).contains(account);
    }

    @Test
    void returnsEmptyWhenEmailIsNotRegistered() {
        String email = "traveler@example.com";
        when(userMapper.findEmailAccountIncludingWithdrawn(email)).thenReturn(Optional.empty());

        assertThat(userService.findEmailAccountIncludingWithdrawn(email)).isEmpty();
    }
}
