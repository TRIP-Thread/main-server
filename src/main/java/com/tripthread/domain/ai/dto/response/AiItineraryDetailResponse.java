package com.tripthread.domain.ai.dto.response;

import com.tripthread.domain.ai.enums.AiItineraryStatus;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public record AiItineraryDetailResponse(
        Long aiItineraryId,
        Long tripId,
        Long baseItineraryId,
        AiItineraryStatus status,
        String title,
        int totalDays,
        long currentTripDays,
        boolean periodMismatch,
        String userPrompt,
        String summaryReason,
        int placeCount,
        List<ItineraryDay> days,
        List<OmittedPlace> omittedPlaces,
        OffsetDateTime savedAt,
        OffsetDateTime createdAt
) {
    public record ItineraryDay(int dayNumber, List<ItineraryPlace> places) {
    }

    public record ItineraryPlace(
            Long placeId, String name, PlaceCategory category, String thumbnailUrl,
            BigDecimal latitude, BigDecimal longitude, int visitOrder, String reason
    ) {
    }

    public record OmittedPlace(Long placeId, String name, PlaceCategory category) {
    }
}
