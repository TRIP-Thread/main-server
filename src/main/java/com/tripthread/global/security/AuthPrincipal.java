package com.tripthread.global.security;

import com.tripthread.domain.user.enums.UserRole;

public record AuthPrincipal(
        Long userId,
        String email,
        UserRole role
) {
}
