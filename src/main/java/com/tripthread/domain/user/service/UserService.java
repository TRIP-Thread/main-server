package com.tripthread.domain.user.service;

import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.dto.UserEmailAccount;
import java.util.Optional;

public interface UserService {

    boolean existsByEmailIncludingWithdrawn(String email);

    boolean existsByNicknameIncludingWithdrawn(String nickname);

    Optional<UserEmailAccount> findEmailAccountIncludingWithdrawn(String email);

    Optional<UserAuthAccount> findAuthAccountByEmail(String email);

    Optional<UserAuthAccount> lockAuthAccountByEmail(String email);

    Optional<UserAuthAccount> lockAuthAccountById(long userId);

    long register(String email, String passwordHash, String nickname);

    void changePassword(long userId, String passwordHash);
}
