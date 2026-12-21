package com.tripthread.domain.plan.dto.response;

import java.util.List;

public record ReorderPlanDayResponse(int dayNumber, List<Long> placeIds, long planningVersion) {
}
