package com.tripthread.domain.plan.service;

import com.tripthread.domain.plan.dto.response.PlanResponse;

public interface PlanService {

    PlanResponse getPlan(Long tripId, Long userId);
}
