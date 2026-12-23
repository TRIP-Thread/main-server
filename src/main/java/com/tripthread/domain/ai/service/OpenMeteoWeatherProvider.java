package com.tripthread.domain.ai.service;

import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 여행 기간이 단기·중기 예보 범위(오늘~15일)에 포함될 때만 Open-Meteo 일별 예보를 보조 컨텍스트로 조회한다.
 * 외부 API 장애·타임아웃 시 빈 목록을 반환해 일정 생성을 막지 않는다.
 */
@Slf4j
@Component
class OpenMeteoWeatherProvider implements TripWeatherProvider {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final Duration TIMEOUT = Duration.ofMillis(1500);
    private static final int FORECAST_HORIZON_DAYS = 15;

    private final ObjectMapper json;
    private final HttpClient http;
    private final boolean enabled;
    private final String baseUrl;

    OpenMeteoWeatherProvider(
            ObjectMapper json,
            @Value("${app.weather.enabled:true}") boolean enabled,
            @Value("${app.weather.base-url:https://api.open-meteo.com/v1/forecast}") String baseUrl) {
        this.json = json;
        this.enabled = enabled;
        this.baseUrl = baseUrl;
        this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    }

    @Override
    public List<DailyWeather> forecast(PlanResponse plan) {
        if (!enabled || plan == null || plan.startDate() == null || plan.endDate() == null
                || plan.totalDays() < 1 || plan.totalDays() > 16 || Thread.currentThread().isInterrupted()) {
            return List.of();
        }
        LocalDate today = LocalDate.now(KST);
        LocalDate horizon = today.plusDays(FORECAST_HORIZON_DAYS);
        if (plan.endDate().isBefore(today) || plan.startDate().isAfter(horizon)) {
            return List.of();
        }
        List<PlanPlace> validCoords = GenerationRun.places(plan)
                .filter(p -> p.latitude() != null && p.longitude() != null
                        && (p.latitude().doubleValue() != 0 || p.longitude().doubleValue() != 0))
                .toList();
        if (validCoords.isEmpty()) {
            return List.of();
        }
        double lat = validCoords.stream().mapToDouble(p -> p.latitude().doubleValue()).average().orElse(0);
        double lon = validCoords.stream().mapToDouble(p -> p.longitude().doubleValue()).average().orElse(0);
        LocalDate queryStart = plan.startDate().isBefore(today) ? today : plan.startDate();
        LocalDate queryEnd = plan.endDate().isAfter(horizon) ? horizon : plan.endDate();
        URI uri = URI.create(String.format(Locale.ROOT,
                "%s?latitude=%.4f&longitude=%.4f&daily=weather_code,temperature_2m_max,temperature_2m_min,"
                        + "precipitation_probability_max&timezone=Asia%%2FSeoul&start_date=%s&end_date=%s",
                baseUrl, lat, lon, queryStart, queryEnd));
        try {
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(TIMEOUT).GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return List.of();
            }
            return parse(response.body(), plan);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (Exception ex) {
            log.debug("일별 날씨 조회를 건너뜁니다. exception={}", ex.getClass().getSimpleName());
            return List.of();
        }
    }

    List<DailyWeather> parse(String body, PlanResponse plan) {
        JsonNode daily = json.readTree(body).path("daily");
        JsonNode times = daily.path("time");
        JsonNode codes = daily.path("weather_code");
        JsonNode maxTemps = daily.path("temperature_2m_max");
        JsonNode minTemps = daily.path("temperature_2m_min");
        JsonNode rainProbs = daily.path("precipitation_probability_max");
        if (!times.isArray() || times.isEmpty()) {
            return List.of();
        }
        Map<LocalDate, DailyWeather> byDate = new HashMap<>();
        for (int i = 0; i < times.size(); i++) {
            LocalDate date = LocalDate.parse(times.get(i).asString());
            int dayNumber = (int) (date.toEpochDay() - plan.startDate().toEpochDay()) + 1;
            if (dayNumber < 1 || dayNumber > plan.totalDays()) {
                continue;
            }
            int code = codes.isArray() && i < codes.size() ? codes.get(i).asInt(-1) : -1;
            String condition = mapCondition(code);
            String label = mapLabel(condition);
            Double minTemp = numberOrNull(minTemps, i);
            Double maxTemp = numberOrNull(maxTemps, i);
            Integer rainProb = intOrNull(rainProbs, i);
            byDate.put(date, new DailyWeather(dayNumber, date, condition, label, minTemp, maxTemp, rainProb));
        }
        List<DailyWeather> result = new ArrayList<>();
        for (int day = 1; day <= plan.totalDays(); day++) {
            DailyWeather weather = byDate.get(plan.startDate().plusDays(day - 1L));
            if (weather != null) {
                result.add(weather);
            }
        }
        return List.copyOf(result);
    }

    static String mapCondition(int wmoCode) {
        if (wmoCode == 0 || wmoCode == 1) {
            return "CLEAR";
        }
        if (wmoCode == 2 || wmoCode == 3 || wmoCode == 45 || wmoCode == 48) {
            return "CLOUDY";
        }
        if ((wmoCode >= 71 && wmoCode <= 77) || wmoCode == 85 || wmoCode == 86) {
            return "SNOW";
        }
        if (wmoCode >= 51) {
            return "RAIN";
        }
        return "CLOUDY";
    }

    static String mapLabel(String condition) {
        return switch (condition) {
            case "CLEAR" -> "맑음";
            case "RAIN" -> "비";
            case "SNOW" -> "눈";
            default -> "흐림";
        };
    }

    private static Double numberOrNull(JsonNode array, int index) {
        if (!array.isArray() || index >= array.size() || array.get(index).isNull()) {
            return null;
        }
        return Math.round(array.get(index).asDouble() * 10.0) / 10.0;
    }

    private static Integer intOrNull(JsonNode array, int index) {
        if (!array.isArray() || index >= array.size() || array.get(index).isNull()) {
            return null;
        }
        return array.get(index).asInt();
    }
}
