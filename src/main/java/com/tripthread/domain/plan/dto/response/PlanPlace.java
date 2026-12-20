package com.tripthread.domain.plan.dto.response;

import java.math.BigDecimal;

public record PlanPlace(
        Long placeId,
        String name,
        String category,
        String thumbnailUrl,
        BigDecimal latitude,
        BigDecimal longitude,
        Integer dayNumber,
        Integer visitOrder
) {
}
