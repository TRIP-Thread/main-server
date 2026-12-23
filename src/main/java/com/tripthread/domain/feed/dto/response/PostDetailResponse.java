package com.tripthread.domain.feed.dto.response;

import com.tripthread.domain.feed.enums.PostPlaceMode;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.user.dto.response.UserSummary;
import java.time.OffsetDateTime;
import java.util.List;

public record PostDetailResponse(
        long postId,
        boolean aiGenerated,
        UserSummary author,
        String content,
        PostPlaceMode placeMode,
        List<DetailImage> images,
        PostCourseResponse course,
        long likeCount,
        boolean liked,
        boolean mine,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    public record DetailImage(long postImageId, String imageUrl, int sortOrder, DetailPlace place) {
    }

    public record DetailPlace(long placeId, String name, PlaceCategory category,
                              String address, String thumbnailUrl) {
    }
}
