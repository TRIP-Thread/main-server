package com.tripthread.domain.user.dto.response;

import com.tripthread.domain.feed.dto.response.CourseSummary;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.time.OffsetDateTime;
import java.util.List;

public record UserPostSummaryResponse(
        long postId,
        boolean aiGenerated,
        UserSummary author,
        String content,
        PlaceMode placeMode,
        List<PostImage> images,
        CourseSummary courseSummary,
        long likeCount,
        boolean liked,
        boolean mine,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    public enum PlaceMode {
        SINGLE, MULTI
    }

    public record PostImage(long postImageId, String imageUrl, int sortOrder, ImagePlace place) {
    }

    public record ImagePlace(long placeId, String name, PlaceCategory category) {
    }
}
