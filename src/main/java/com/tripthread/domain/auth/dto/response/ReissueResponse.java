package com.tripthread.domain.auth.dto.response;

public record ReissueResponse(String accessToken, String tokenType, long expiresInSeconds) {
}
