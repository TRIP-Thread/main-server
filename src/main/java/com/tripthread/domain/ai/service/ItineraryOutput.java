package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.dto.GeneratedItinerary;
import com.tripthread.domain.ai.dto.GeneratedItinerary.Visit;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;

final class ItineraryOutput {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .withCoercionConfig(String.class, config -> config
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .build();

    private ItineraryOutput() {}

    private record Interpretation(List<ItineraryConstraints.Rule> rules) {}

    static List<ItineraryConstraints.Rule> parseRules(String text, PlanResponse plan) {
        Interpretation result = JSON.readValue(text, Interpretation.class);
        require(result != null);
        ItineraryConstraints.validate(result.rules(), plan);
        return List.copyOf(result.rules());
    }

    static GeneratedItinerary parse(String text, PlanResponse plan) {
        return validate(JSON.readValue(text, GeneratedItinerary.class), plan);
    }

    static GeneratedItinerary validate(GeneratedItinerary result, PlanResponse plan) {
        require(result != null && validText(result.title(), 100));
        require(result.summaryReason() != null && !result.summaryReason().isBlank()
                && result.summaryReason().getBytes(StandardCharsets.UTF_8).length <= 65535);
        Map<Long, PlanPlace> remaining = GenerationRun.places(plan)
                .collect(Collectors.toMap(PlanPlace::placeId, Function.identity()));
        require(result.visits() != null && !result.visits().isEmpty() && result.visits().size() <= remaining.size());
        Map<Integer, Integer> orders = new HashMap<>();
        for (Visit visit : result.visits()) {
            require(visit != null && visit.dayNumber() >= 1 && visit.dayNumber() <= plan.totalDays());
            require(visit.visitOrder() == orders.merge(visit.dayNumber(), 1, Integer::sum));
            require(validText(visit.reason(), 500));
            PlanPlace place = remaining.remove(visit.placeId());
            require(place != null && inRange(place.latitude(), 90) && inRange(place.longitude(), 180));
        }
        return result;
    }

    private static boolean inRange(BigDecimal coordinate, int limit) {
        return coordinate != null && coordinate.abs().compareTo(BigDecimal.valueOf(limit)) <= 0;
    }

    private static boolean validText(String text, int max) {
        return text != null && !text.isBlank() && text.codePointCount(0, text.length()) <= max;
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
        }
    }
}
