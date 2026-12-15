package com.tripthread.domain.trip.dto.response;

import com.tripthread.domain.trip.domain.Trip;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public record CreateTripResponse(
        Long tripId,
        String title,
        LocalDate startDate,
        LocalDate endDate,
        long totalDays,
        int memberCount,
        long planningVersion
) {
    public static CreateTripResponse from(Trip trip) {
        return new CreateTripResponse(
                trip.getId(),
                trip.getTitle(),
                trip.getStartDate(),
                trip.getEndDate(),
                ChronoUnit.DAYS.between(trip.getStartDate(), trip.getEndDate()) + 1,
                1,
                trip.getPlanningVersion()
        );
    }
}
