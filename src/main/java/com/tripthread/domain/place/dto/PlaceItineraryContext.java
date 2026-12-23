package com.tripthread.domain.place.dto;

public record PlaceItineraryContext(
        Long placeId,
        String region,
        String address,
        String description,
        String aiSummary
) {
}
