package com.tripthread.domain.plan.service;

import com.tripthread.domain.plan.dto.response.DayRouteResponse;

public interface DayRouteService {
    DayRouteResponse getDayRoute(Long tripId, Long userId, int dayNumber, long expectedVersion);
}
