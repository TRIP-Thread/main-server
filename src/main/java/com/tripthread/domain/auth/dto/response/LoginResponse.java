package com.tripthread.domain.auth.dto.response;

import com.tripthread.domain.user.enums.UserRole;

public record LoginResponse(String accessToken, String tokenType, long expiresInSeconds, User user) {

    public record User(long userId, String email, String nickname, String profileImageUrl, UserRole role) {
    }
}
