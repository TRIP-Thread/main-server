package com.tripthread.domain.plan.service;

import com.tripthread.domain.plan.dto.response.PlanPlaceRegistration;
import java.util.List;
import java.util.Map;

public interface PlanRegistrationService {
    Map<Long, PlanPlaceRegistration> getRegistrations(Long tripId, List<Long> placeIds);
}
