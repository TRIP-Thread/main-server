package com.tripthread.domain.place.dto;

import com.tripthread.domain.place.enums.PlaceCategory;
import java.math.BigDecimal;

public record PlaceSummary(
        Long placeId,
        String name,
        PlaceCategory category,
        String thumbnailUrl,
        BigDecimal latitude,
        BigDecimal longitude
) {
}
