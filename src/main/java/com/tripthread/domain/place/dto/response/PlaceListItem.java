package com.tripthread.domain.place.dto.response;

import com.tripthread.domain.place.enums.PlaceCategory;
import java.math.BigDecimal;

public record PlaceListItem(
        long placeId,
        String name,
        String region,
        PlaceCategory category,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        String thumbnailUrl,
        boolean bookmarked
) {
}
