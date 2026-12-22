package com.tripthread.domain.user.dto.response;

public record UserProfileResponse(long userId, String nickname, String profileImageUrl, long postCount) {

    public UserSummary toSummary() {
        return new UserSummary(userId, nickname, profileImageUrl);
    }
}
