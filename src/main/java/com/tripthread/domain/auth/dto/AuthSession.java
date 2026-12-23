package com.tripthread.domain.auth.dto;

import com.tripthread.domain.auth.dto.response.LoginResponse;

public record AuthSession(
        String accessToken,
        String refreshToken,
        long expiresInSeconds,
        LoginResponse.User user
) {
}
