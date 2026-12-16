package com.tripthread.domain.user.service;

import com.tripthread.domain.user.dto.UserEmailAccount;
import com.tripthread.domain.user.mapper.UserMapper;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserServiceImpl implements UserService {

    private final UserMapper userMapper;

    @Override
    public boolean existsByEmailIncludingWithdrawn(String email) {
        return userMapper.existsByEmailIncludingWithdrawn(email);
    }

    @Override
    public boolean existsByNicknameIncludingWithdrawn(String nickname) {
        return userMapper.existsByNicknameIncludingWithdrawn(nickname);
    }

    @Override
    public Optional<UserEmailAccount> findEmailAccountIncludingWithdrawn(String email) {
        return userMapper.findEmailAccountIncludingWithdrawn(email);
    }
}
