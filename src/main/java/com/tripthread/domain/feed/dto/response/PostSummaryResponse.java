package com.tripthread.domain.feed.dto.response;

import com.tripthread.domain.feed.enums.PostPlaceMode;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.user.dto.response.UserSummary;
import java.time.OffsetDateTime;
import java.util.List;

public record PostSummaryResponse(
        long postId,
        boolean aiGenerated,
        UserSummary author,
        String content,
        PostPlaceMode placeMode,
        List<SummaryImage> images,
        CourseSummary courseSummary,
        long likeCount,
        boolean liked,
        boolean mine,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    public record SummaryImage(long postImageId, String imageUrl, int sortOrder, SummaryPlace place) {
    }

    public record SummaryPlace(long placeId, String name, PlaceCategory category) {
    }
}
