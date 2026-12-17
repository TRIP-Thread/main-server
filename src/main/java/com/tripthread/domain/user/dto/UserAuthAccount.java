package com.tripthread.domain.user.dto;

import com.tripthread.domain.user.enums.UserRole;

public record UserAuthAccount(
        long id,
        String email,
        String passwordHash,
        String nickname,
        String profileImageUrl,
        UserRole role,
        boolean withdrawn
) {
}
