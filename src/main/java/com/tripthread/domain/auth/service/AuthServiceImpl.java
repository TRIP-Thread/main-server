package com.tripthread.domain.auth.service;

import com.tripthread.domain.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserService userService;

    @Override
    public boolean isEmailAvailable(String email) {
        return !userService.existsByEmailIncludingWithdrawn(email);
    }

    @Override
    public boolean isNicknameAvailable(String nickname) {
        return !userService.existsByNicknameIncludingWithdrawn(nickname);
    }
}
