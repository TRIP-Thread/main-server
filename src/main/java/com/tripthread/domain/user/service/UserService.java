package com.tripthread.domain.user.service;

import com.tripthread.domain.user.dto.UserEmailAccount;
import java.util.Optional;

public interface UserService {

    boolean existsByEmailIncludingWithdrawn(String email);

    boolean existsByNicknameIncludingWithdrawn(String nickname);

    Optional<UserEmailAccount> findEmailAccountIncludingWithdrawn(String email);
}
