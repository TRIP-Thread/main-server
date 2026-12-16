package com.tripthread.domain.user.mapper;

import com.tripthread.domain.user.dto.UserEmailAccount;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserMapper {

    boolean existsByEmailIncludingWithdrawn(String email);

    boolean existsByNicknameIncludingWithdrawn(String nickname);

    Optional<UserEmailAccount> findEmailAccountIncludingWithdrawn(String email);
}
