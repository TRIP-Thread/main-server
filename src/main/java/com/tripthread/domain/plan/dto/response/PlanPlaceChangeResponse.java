package com.tripthread.domain.plan.dto.response;

public record PlanPlaceChangeResponse(
        Long placeId,
        Status status,
        Integer dayNumber,
        Integer visitOrder,
        long planningVersion
) {
    public enum Status {
        UNREGISTERED,
        CANDIDATE,
        DAY
    }
}
