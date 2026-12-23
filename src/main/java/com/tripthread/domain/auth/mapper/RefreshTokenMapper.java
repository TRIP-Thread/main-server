package com.tripthread.domain.auth.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RefreshTokenMapper {

    void insert(@Param("userId") long userId, @Param("tokenHash") String tokenHash,
                @Param("expiresInSeconds") long expiresInSeconds);

    int revokeForRotation(@Param("userId") long userId, @Param("tokenHash") String tokenHash);

    void revoke(@Param("userId") long userId, @Param("tokenHash") String tokenHash);

    void revokeAllActive(long userId);
}
