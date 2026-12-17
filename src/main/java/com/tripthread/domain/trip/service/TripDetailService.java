package com.tripthread.domain.trip.service;

import com.tripthread.domain.trip.dto.response.TripDetailResponse;

public interface TripDetailService {

    TripDetailResponse getTripDetail(Long tripId, Long userId);
}
