package com.tripthread.domain.trip.service;

import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.request.UpdateTripPeriodRequest;
import com.tripthread.domain.trip.dto.response.CreateTripResponse;
import com.tripthread.domain.trip.dto.response.UpdateTripPeriodResponse;
import java.time.LocalDateTime;
import java.util.function.Supplier;

public interface TripService {

    CreateTripResponse createTrip(Long userId, CreateTripRequest request);

    UpdateTripPeriodResponse updateTripPeriod(Long tripId, Long userId, UpdateTripPeriodRequest request);

    void leaveTrip(Long tripId, Long userId);

    void leaveAllTripsOnWithdraw(Long userId);

    Trip requireActiveMember(Long tripId, Long userId);

    Trip requireActiveMemberForUpdate(Long tripId, Long userId);

    boolean lockActiveTrip(Long tripId);

    /** Runs acceptance in a transaction that can retry after a pending last-member departure. */
    <T> T executeInvitationAcceptance(Supplier<T> action);

    /** Checks departure priority with the trip row locked, before accepting the invitation. */
    void confirmInvitationAcceptance(Long tripId);

    /** Registers or reactivates the invitee in the transaction holding the trip row lock. */
    void activateInvitedMember(Long tripId, Long userId, LocalDateTime joinedAt);

    boolean isActiveMember(Long tripId, Long userId);

    /** Compares and advances the schedule version while the caller holds the active trip row lock. */
    long incrementPlanningVersion(Trip lockedTrip, long expectedVersion);
}
