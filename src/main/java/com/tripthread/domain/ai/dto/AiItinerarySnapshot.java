package com.tripthread.domain.ai.dto;

import com.tripthread.domain.ai.enums.AiItineraryStatus;
import java.util.List;

public record AiItinerarySnapshot(
        Long aiItineraryId,
        Long tripId,
        AiItineraryStatus status,
        int totalDays,
        List<Placement> places
) {
    public AiItinerarySnapshot {
        places = List.copyOf(places);
    }

    public record Placement(int dayNumber, int visitOrder, Long placeId) {
    }
}
