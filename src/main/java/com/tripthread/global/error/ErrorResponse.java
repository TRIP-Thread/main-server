package com.tripthread.global.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ErrorResponse(
        boolean success,
        String code,
        String message,
        List<FieldErrorDetail> errors,
        Map<String, Object> details,
        OffsetDateTime timestamp
) {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    public static ErrorResponse of(ErrorCode errorCode) {
        return new ErrorResponse(
                false,
                errorCode.name(),
                errorCode.getMessage(),
                null,
                null,
                OffsetDateTime.now(KST)
        );
    }

    public static ErrorResponse of(ErrorCode errorCode, String message, Map<String, Object> details) {
        Map<String, Object> safeDetails = (details == null || details.isEmpty()) ? null : details;
        return new ErrorResponse(
                false,
                errorCode.name(),
                message,
                null,
                safeDetails,
                OffsetDateTime.now(KST)
        );
    }

    public static ErrorResponse ofFieldErrors(ErrorCode errorCode, List<FieldErrorDetail> errors) {
        return new ErrorResponse(
                false,
                errorCode.name(),
                errorCode.getMessage(),
                errors,
                null,
                OffsetDateTime.now(KST)
        );
    }

    public record FieldErrorDetail(String field, String reason) {
    }
}
