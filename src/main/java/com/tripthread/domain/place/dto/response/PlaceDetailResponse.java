package com.tripthread.domain.place.dto.response;

import com.tripthread.domain.place.enums.PlaceCategory;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record PlaceDetailResponse(
        long placeId,
        String name,
        String region,
        PlaceCategory category,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        String thumbnailUrl,
        String description,
        boolean bookmarked,
        PlaceAiSummary aiSummary
) {
    public record PlaceAiSummary(String summaryText, String summaryType, OffsetDateTime generatedAt) {
    }
}
