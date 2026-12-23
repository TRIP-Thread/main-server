package com.tripthread.domain.ai.service;

import com.tripthread.domain.plan.dto.response.PlanResponse;
import java.time.LocalDate;
import java.util.List;

interface TripWeatherProvider {

    TripWeatherProvider NONE = plan -> List.of();

    List<DailyWeather> forecast(PlanResponse plan);

    record DailyWeather(
            int dayNumber,
            LocalDate date,
            String condition,
            String label,
            Double minTempC,
            Double maxTempC,
            Integer rainProbabilityPct
    ) {
        boolean rainyOrSnowy() {
            return "RAIN".equals(condition) || "SNOW".equals(condition);
        }

        boolean clear() {
            return "CLEAR".equals(condition);
        }
    }
}
