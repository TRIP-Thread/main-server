package com.tripthread.domain.place.dto.response;

import com.tripthread.domain.feed.dto.response.CourseSummary;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.time.OffsetDateTime;
import java.util.List;

public record PlacePostResponse(
        long postId,
        boolean aiGenerated,
        PostAuthor author,
        String content,
        String placeMode,
        List<PostImage> images,
        CourseSummary courseSummary,
        long likeCount,
        boolean liked,
        boolean mine,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    public record PostAuthor(long userId, String nickname, String profileImageUrl) {
    }

    public record PostImage(long postImageId, String imageUrl, int sortOrder, ImagePlace place) {
    }

    public record ImagePlace(long placeId, String name, PlaceCategory category) {
    }
}
