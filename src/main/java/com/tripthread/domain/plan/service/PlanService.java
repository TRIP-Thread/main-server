package com.tripthread.domain.plan.service;

import com.tripthread.domain.plan.dto.request.AddPlanPlaceRequest;
import com.tripthread.domain.plan.dto.response.AddPlanPlaceResponse;
import com.tripthread.domain.plan.dto.response.PlanResponse;

public interface PlanService {

    PlanResponse getPlan(Long tripId, Long userId);

    AddPlanPlaceResponse addPlace(Long tripId, Long userId, AddPlanPlaceRequest request);
}
