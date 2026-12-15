package com.tripthread.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.tripthread.domain.user.service.UserService;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private UserService userService;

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
}
