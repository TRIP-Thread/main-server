package com.tripthread.domain.user.service;

import com.tripthread.domain.user.domain.NewUser;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.dto.UserEmailAccount;
import com.tripthread.domain.user.mapper.UserMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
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

    @Override
    public Optional<UserAuthAccount> findAuthAccountByEmail(String email) {
        return userMapper.findAuthAccountByEmail(email);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UserAuthAccount> lockAuthAccountByEmail(String email) {
        return userMapper.findAuthAccountByEmailForUpdate(email);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UserAuthAccount> lockAuthAccountById(long userId) {
        return userMapper.findAuthAccountByIdForUpdate(userId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long register(String email, String passwordHash, String nickname) {
        NewUser user = new NewUser(email, passwordHash, nickname);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException ex) {
            String message = ex.getMostSpecificCause().getMessage();
            if (hasDuplicateKey(message, "uk_users_email")) {
                throw new BusinessException(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS);
            }
            if (hasDuplicateKey(message, "uk_users_nickname")) {
                throw new BusinessException(ErrorCode.USER_NICKNAME_ALREADY_EXISTS);
            }
            throw ex;
        }
        return user.getId();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void changePassword(long userId, String passwordHash) {
        if (userMapper.updatePassword(userId, passwordHash) != 1) {
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
        }
    }

    private boolean hasDuplicateKey(String message, String key) {
        return message != null && (message.endsWith("'" + key + "'") || message.endsWith("." + key + "'"));
    }
}
