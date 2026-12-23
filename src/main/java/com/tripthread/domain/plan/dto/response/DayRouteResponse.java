package com.tripthread.domain.plan.dto.response;

import java.util.List;

public record DayRouteResponse(
        long planningVersion, int dayNumber, long distanceMeters, long durationSeconds, List<Leg> legs
) {
    public record Leg(
            Long fromPlaceId, Long toPlaceId, int distanceMeters, int durationSeconds, List<Point> path
    ) {
    }

    public record Point(double latitude, double longitude) {
    }
}
