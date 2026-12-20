package com.tripthread.domain.plan.dto.response;

import java.time.LocalDate;
import java.util.List;

public record PlanResponse(
        Long tripId,
        LocalDate startDate,
        LocalDate endDate,
        long totalDays,
        long planningVersion,
        List<PlanPlace> candidates,
        List<Day> days
) {
    public record Day(int dayNumber, LocalDate date, List<PlanPlace> places) {
    }
}
