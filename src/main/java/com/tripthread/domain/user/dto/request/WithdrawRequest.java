package com.tripthread.domain.user.dto.request;

import jakarta.validation.constraints.NotEmpty;

public record WithdrawRequest(
        @NotEmpty(message = "현재 비밀번호는 필수입니다.") String currentPassword
) {
}
