package com.tripthread.global.response;

import java.time.OffsetDateTime;
import java.time.ZoneId;

public record ApiResponse<T>(
        boolean success,
        T data,
        OffsetDateTime timestamp
) {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, OffsetDateTime.now(KST));
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(true, null, OffsetDateTime.now(KST));
    }
}
