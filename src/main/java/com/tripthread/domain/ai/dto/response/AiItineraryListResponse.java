package com.tripthread.domain.ai.dto.response;

import java.time.OffsetDateTime;
import java.util.List;

public record AiItineraryListResponse(
        Long tripId,
        int savedCount,
        int maxSaveLimit,
        long currentTripDays,
        List<SavedItinerary> items
) {
    public record SavedItinerary(
            Long aiItineraryId,
            String title,
            int totalDays,
            boolean periodMismatch,
            int placeCount,
            String summaryReason,
            String savedByNickname,
            OffsetDateTime savedAt,
            OffsetDateTime createdAt
    ) {
    }
}
