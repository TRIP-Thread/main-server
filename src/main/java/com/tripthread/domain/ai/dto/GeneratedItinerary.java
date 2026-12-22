package com.tripthread.domain.ai.dto;

import java.util.List;

public record GeneratedItinerary(String title, String summaryReason, List<Visit> visits) {

    public record Visit(long placeId, int dayNumber, int visitOrder, String reason) {
    }
}
