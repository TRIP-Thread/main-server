package com.tripthread.domain.user.service;

import com.tripthread.domain.user.domain.NewUser;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.mapper.UserMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("bootstrap")
@ConditionalOnProperty(name = "app.bootstrap.target", havingValue = "admin")
@RequiredArgsConstructor
public class AdminUserSeedServiceImpl implements AdminUserSeedService {
    private final UserMapper userMapper;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean createAdminIfAbsent(String email, String passwordHash, String nickname) {
        var existing = userMapper.findAuthAccountByEmailForUpdate(email);
        if (existing.isPresent()) {
            return skipExisting(existing.get());
        }
        if (userMapper.existsByNicknameIncludingWithdrawn(nickname)) {
            var concurrentAccount = userMapper.findAuthAccountByEmail(email);
            if (concurrentAccount.isPresent()) {
                return skipExisting(concurrentAccount.get());
            }
            throw new BusinessException(ErrorCode.USER_NICKNAME_ALREADY_EXISTS);
        }

        // 신규 이메일에는 잠글 행이 없으므로 동시 등록은 UNIQUE 제약으로 차단한다.
        try {
            userMapper.insertAdmin(new NewUser(email, passwordHash, nickname));
        } catch (DuplicateKeyException ex) {
            // READ COMMITTED에서 먼저 커밋된 계정을 확인한다. 읽기 전용 재조회로 고유 키 잠금 승격을 피한다.
            var concurrentAccount = userMapper.findAuthAccountByEmail(email);
            if (concurrentAccount.isPresent()) {
                return skipExisting(concurrentAccount.get());
            }
            String message = ex.getMostSpecificCause().getMessage();
            if (hasDuplicateKey(message, "uk_users_nickname")) {
                throw new BusinessException(ErrorCode.USER_NICKNAME_ALREADY_EXISTS);
            }
            if (hasDuplicateKey(message, "uk_users_email")) {
                throw new BusinessException(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS);
            }
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR, "ADMIN 생성 중 고유 키 충돌이 발생했습니다.");
        }
        return true;
    }

    private boolean skipExisting(UserAuthAccount account) {
        if (account.withdrawn()) {
            throw new BusinessException(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS, "탈퇴 계정의 이메일로 ADMIN을 생성할 수 없습니다.");
        }
        if (account.role() != UserRole.ADMIN) {
            throw new BusinessException(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS, "기존 USER 계정을 ADMIN으로 승격할 수 없습니다.");
        }
        return false;
    }

    private boolean hasDuplicateKey(String message, String key) {
        return message != null && (message.endsWith("'" + key + "'") || message.endsWith("." + key + "'"));
    }
}
