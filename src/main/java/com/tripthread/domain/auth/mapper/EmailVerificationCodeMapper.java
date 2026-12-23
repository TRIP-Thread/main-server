package com.tripthread.domain.auth.mapper;

import com.tripthread.domain.auth.domain.EmailVerificationCode;
import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import java.time.LocalDateTime;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface EmailVerificationCodeMapper {

    Optional<EmailVerificationCode> findLatestForUpdate(
            @Param("email") String email,
            @Param("purpose") EmailVerificationPurpose purpose
    );

    LocalDateTime currentTime();

    void insert(
            @Param("email") String email,
            @Param("purpose") EmailVerificationPurpose purpose,
            @Param("codeHash") String codeHash,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("expiresAt") LocalDateTime expiresAt
    );

    int incrementFailedAttempts(@Param("id") long id);

    void markVerified(@Param("id") long id, @Param("verifiedAt") LocalDateTime verifiedAt);

    int markUsed(@Param("id") long id, @Param("email") String email, @Param("usedAt") LocalDateTime usedAt);
}
