package com.tripthread.domain.user.service;

import com.tripthread.domain.auth.service.AuthService;
import com.tripthread.domain.feed.service.PostWithdrawalService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.dto.response.NicknameResponse;
import com.tripthread.domain.user.dto.response.ProfileImageResponse;
import com.tripthread.domain.user.mapper.UserMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.storage.FileStorageService;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class UserAccountServiceImpl implements UserAccountService {

    private static final int BCRYPT_MAX_BYTES = 72;
    private static final String PROFILE_IMAGE_CATEGORY = "profiles";

    private final PlatformTransactionManager transactionManager;
    private final UserMapper userMapper;
    private final FileStorageService storage;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;
    private final PostWithdrawalService postWithdrawalService;
    private final TripService tripService;

    @Override
    @Transactional
    public NicknameResponse updateNickname(long userId, String nickname) {
        UserAuthAccount account = lockActiveAccount(userId);
        if (account.nickname().equals(nickname)) {
            return new NicknameResponse(userId, account.nickname());
        }
        // 대소문자만 바꿔도 DB 정렬 규칙상 본인과 일치할 수 있다.
        if (userMapper.existsOtherByNicknameIncludingWithdrawn(userId, nickname)) {
            throw new BusinessException(ErrorCode.USER_NICKNAME_ALREADY_EXISTS);
        }
        try {
            requireUpdated(userMapper.updateNickname(userId, nickname));
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.USER_NICKNAME_ALREADY_EXISTS);
        }
        return new NicknameResponse(userId, nickname);
    }

    @Override
    public ProfileImageResponse updateProfileImage(long userId, MultipartFile image) {
        findActiveAccount(userId);
        var upload = new ProfileUpload();
        try {
            String url = outsideTransaction(() -> upload.store(image));
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                lockActiveAccount(userId);
                requireUpdated(userMapper.updateProfileImage(userId, url));
                if (TransactionSynchronizationManager.isSynchronizationActive()) {
                    TransactionSynchronizationManager.registerSynchronization(upload);
                }
            });
            return new ProfileImageResponse(userId, url);
        } catch (RuntimeException | Error ex) {
            upload.discard();
            throw ex;
        }
    }

    @Override
    @Transactional
    public ProfileImageResponse deleteProfileImage(long userId) {
        if (lockActiveAccount(userId).profileImageUrl() != null) {
            requireUpdated(userMapper.updateProfileImage(userId, null));
        }
        return new ProfileImageResponse(userId, null);
    }

    @Override
    public void withdraw(long userId, String currentPassword) {
        UserAuthAccount account = findActiveAccount(userId);
        if (currentPassword.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES
                || !outsideTransaction(() -> passwordEncoder.matches(currentPassword, account.passwordHash()))) {
            throw new BusinessException(ErrorCode.USER_INVALID_CURRENT_PASSWORD);
        }

        var withdrawal = new TransactionTemplate(transactionManager);
        withdrawal.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        withdrawal.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        withdrawal.executeWithoutResult(status -> {
            // 여행방 쓰기의 FK 검사와 같은 순서로 trips → users 잠금을 획득한다.
            tripService.leaveAllTripsOnWithdraw(userId);
            UserAuthAccount locked = lockActiveAccount(userId);
            if (!account.passwordHash().equals(locked.passwordHash())) {
                throw new BusinessException(ErrorCode.USER_INVALID_CURRENT_PASSWORD);
            }
            requireUpdated(userMapper.softDelete(userId));
            authService.revokeAllRefreshTokens(userId);
            postWithdrawalService.deletePostsOnWithdraw(userId);
        });
    }

    private UserAuthAccount findActiveAccount(long userId) {
        return outsideTransaction(() -> userMapper.findAuthAccountById(userId))
                .filter(account -> !account.withdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMON_UNAUTHORIZED));
    }

    private <T> T outsideTransaction(Supplier<T> action) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            return action.get();
        }
        var suspended = new TransactionTemplate(transactionManager);
        suspended.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);
        return suspended.execute(status -> action.get());
    }

    private UserAuthAccount lockActiveAccount(long userId) {
        return userMapper.findAuthAccountByIdForUpdate(userId)
                .filter(account -> !account.withdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMON_UNAUTHORIZED));
    }

    private void requireUpdated(int rows) {
        if (rows != 1) {
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
        }
    }

    // 외부 트랜잭션 롤백과 execute 예외가 겹쳐도 신규 파일은 한 번만 정리한다.
    private final class ProfileUpload implements TransactionSynchronization {
        private String pendingUrl;

        private String store(MultipartFile image) {
            pendingUrl = storage.storeImage(image, PROFILE_IMAGE_CATEGORY);
            return pendingUrl;
        }

        @Override
        public void afterCompletion(int status) {
            if (status == STATUS_COMMITTED) {
                pendingUrl = null;
            } else {
                discard();
            }
        }

        private void discard() {
            if (pendingUrl != null) {
                String url = pendingUrl;
                pendingUrl = null;
                storage.deleteQuietly(url);
            }
        }
    }
}
