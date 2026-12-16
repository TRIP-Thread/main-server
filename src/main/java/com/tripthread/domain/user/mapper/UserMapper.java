package com.tripthread.domain.user.mapper;

import com.tripthread.domain.user.domain.NewUser;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.dto.UserEmailAccount;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserMapper {

    boolean existsByEmailIncludingWithdrawn(String email);

    boolean existsByNicknameIncludingWithdrawn(String nickname);

    Optional<UserEmailAccount> findEmailAccountIncludingWithdrawn(String email);

    Optional<UserAuthAccount> findAuthAccountByEmail(String email);

    Optional<UserAuthAccount> findAuthAccountByEmailForUpdate(String email);

    Optional<UserAuthAccount> findAuthAccountByIdForUpdate(long userId);

    void insert(NewUser user);

    int updatePassword(@Param("userId") long userId, @Param("passwordHash") String passwordHash);
}
