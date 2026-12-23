package com.tripthread.domain.plan.service;

public interface PlanPlaceService {

    /** Moves out-of-range places in the transaction holding the trip row lock. */
    void movePlacesOutsidePeriodToCandidates(Long tripId, long totalDays);
}
