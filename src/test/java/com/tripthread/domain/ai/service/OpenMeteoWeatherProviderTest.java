package com.tripthread.domain.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class OpenMeteoWeatherProviderTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void parsesDailyWeatherCodesIntoTripDays() {
        var provider = new OpenMeteoWeatherProvider(json, false, "https://example.invalid");
        var start = LocalDate.of(2027, 1, 8);
        var plan = new PlanResponse(1L, start, start.plusDays(2), 3, 1,
                List.of(new PlanPlace(1L, "오름", "ATTRACTION", null,
                        new BigDecimal("33.4"), new BigDecimal("126.6"), null, null)),
                List.of());
        String body = """
                {
                  "daily": {
                    "time": ["2027-01-08", "2027-01-09", "2027-01-10"],
                    "weather_code": [0, 63, 73],
                    "temperature_2m_min": [6.1, 5.2, 1.0],
                    "temperature_2m_max": [14.3, 11.8, 6.5],
                    "precipitation_probability_max": [10, 85, 70]
                  }
                }
                """;

        var daily = provider.parse(body, plan);

        assertThat(daily).hasSize(3);
        assertThat(daily.get(0).condition()).isEqualTo("CLEAR");
        assertThat(daily.get(0).label()).isEqualTo("맑음");
        assertThat(daily.get(1).condition()).isEqualTo("RAIN");
        assertThat(daily.get(1).rainyOrSnowy()).isTrue();
        assertThat(daily.get(1).rainProbabilityPct()).isEqualTo(85);
        assertThat(daily.get(2).condition()).isEqualTo("SNOW");
        assertThat(daily.get(2).rainyOrSnowy()).isTrue();
    }

    @Test
    void returnsEmptyWhenDisabledOrOutsideForecastWindow() {
        var provider = new OpenMeteoWeatherProvider(json, true, "http://127.0.0.1:1/unreachable");
        var farFuture = LocalDate.now().plusDays(40);
        var plan = new PlanResponse(1L, farFuture, farFuture.plusDays(2), 3, 1,
                List.of(new PlanPlace(1L, "오름", "ATTRACTION", null,
                        new BigDecimal("33.4"), new BigDecimal("126.6"), null, null)),
                List.of());

        assertThat(provider.forecast(plan)).isEmpty();
    }
}
