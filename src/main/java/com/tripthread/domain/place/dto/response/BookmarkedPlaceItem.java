package com.tripthread.domain.place.dto.response;

import com.tripthread.domain.place.enums.PlaceCategory;
import java.time.OffsetDateTime;

public record BookmarkedPlaceItem(
        long placeId,
        String name,
        String region,
        PlaceCategory category,
        String address,
        String thumbnailUrl,
        OffsetDateTime bookmarkedAt
) {
}
