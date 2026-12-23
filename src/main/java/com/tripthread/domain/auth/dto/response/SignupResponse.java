package com.tripthread.domain.auth.dto.response;

import com.tripthread.domain.user.enums.UserRole;

public record SignupResponse(long userId, String email, String nickname, UserRole role) {
}
