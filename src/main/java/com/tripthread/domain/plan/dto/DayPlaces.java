package com.tripthread.domain.plan.dto;

import java.util.List;

public record DayPlaces(int dayNumber, List<Long> placeIds) {
}
