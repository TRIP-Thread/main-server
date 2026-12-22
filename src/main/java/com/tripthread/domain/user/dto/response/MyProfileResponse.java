package com.tripthread.domain.user.dto.response;

import com.tripthread.domain.user.enums.UserRole;
import java.time.OffsetDateTime;

public record MyProfileResponse(
        long userId,
        String email,
        String nickname,
        String profileImageUrl,
        UserRole role,
        long postCount,
        long bookmarkedPlaceCount,
        OffsetDateTime createdAt
) {
}
