package com.tripthread.domain.trip.dto.response;

import java.time.LocalDate;

public record UpdateTripPeriodResponse(
        Long tripId,
        LocalDate startDate,
        LocalDate endDate,
        long totalDays,
        long planningVersion
) {
}
