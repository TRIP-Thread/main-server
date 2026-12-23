package com.tripthread.domain.plan.dto.response;

public record AddPlanPlaceResponse(
        Long placeId,
        Status status,
        Integer dayNumber,
        Integer visitOrder,
        long planningVersion
) {
    public enum Status {
        CANDIDATE,
        DAY
    }
}
