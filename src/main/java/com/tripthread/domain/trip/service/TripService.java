package com.tripthread.domain.trip.service;

import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.response.CreateTripResponse;

public interface TripService {

    CreateTripResponse createTrip(Long userId, CreateTripRequest request);

    Trip requireActiveMember(Long tripId, Long userId);

    Trip requireActiveMemberForUpdate(Long tripId, Long userId);

    boolean isActiveMember(Long tripId, Long userId);
}
