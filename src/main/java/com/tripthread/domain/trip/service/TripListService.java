package com.tripthread.domain.trip.service;

import com.tripthread.domain.trip.dto.response.TripListItem;
import com.tripthread.global.response.PageResponse;

public interface TripListService {

    PageResponse<TripListItem> findTrips(Long userId, int page, int size, Long placeId);
}
