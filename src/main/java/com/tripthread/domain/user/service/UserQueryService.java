package com.tripthread.domain.user.service;

import com.tripthread.domain.user.dto.response.MyProfileResponse;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse;
import com.tripthread.domain.user.dto.response.UserProfileResponse;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.global.response.PageResponse;

public interface UserQueryService {

    MyProfileResponse getMyProfile(long viewerId);

    PageResponse<UserSummary> findUsers(long viewerId, String nickname, boolean excludeMe, int page, int size);

    UserProfileResponse getProfile(long viewerId, long userId);

    PageResponse<UserPostSummaryResponse> findPosts(long viewerId, long userId, int page, int size);
}
