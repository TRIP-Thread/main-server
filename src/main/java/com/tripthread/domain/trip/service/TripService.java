package com.tripthread.domain.trip.service;

import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.response.CreateTripResponse;
import java.time.LocalDateTime;

public interface TripService {

    CreateTripResponse createTrip(Long userId, CreateTripRequest request);

    void leaveTrip(Long tripId, Long userId);

    void leaveAllTripsOnWithdraw(Long userId);

    Trip requireActiveMember(Long tripId, Long userId);

    Trip requireActiveMemberForUpdate(Long tripId, Long userId);

    boolean lockActiveTrip(Long tripId);

    /** Registers or reactivates the invitee in the transaction holding the trip row lock. */
    void activateInvitedMember(Long tripId, Long userId, LocalDateTime joinedAt);

    boolean isActiveMember(Long tripId, Long userId);
}
