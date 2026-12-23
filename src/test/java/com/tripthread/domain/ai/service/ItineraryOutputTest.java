package com.tripthread.domain.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.global.error.BusinessException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ItineraryOutputTest {

    private static final String VISIT = """
            {"placeId":1,"dayNumber":1,"visitOrder":1,"reason":"카페 먼저"}""";
    private static final String ANSWER = """
            {"title":"여행","summaryReason":"가까운 순서","visits":[%s]}""";

    @Test
    void acceptsSubsetAndResetsOrderPerDay() {
        String second = VISIT.replace("placeId\":1", "placeId\":2").replace("dayNumber\":1", "dayNumber\":2");
        assertThat(ItineraryOutput.parse(ANSWER.formatted(VISIT), plan(33, 126)).visits()).hasSize(1);
        assertThat(ItineraryOutput.parse(ANSWER.formatted(VISIT + "," + second), plan(33, 126)).visits()).hasSize(2);
    }

    @Test
    void rejectsUnknownRepeatedMisorderedOrOutOfRangePlacesAndInvalidJson() {
        for (String visit : List.of("", "null", VISIT.replace("placeId\":1", "placeId\":3"),
                VISIT + "," + VISIT.replace("visitOrder\":1", "visitOrder\":2"),
                VISIT.replace("dayNumber\":1", "dayNumber\":0"), VISIT.replace("dayNumber\":1", "dayNumber\":3"),
                VISIT.replace("visitOrder\":1", "visitOrder\":2"), VISIT.replace("placeId\":1", "placeId\":1.1"),
                VISIT.replace("placeId\":1", "placeId\":\"1\""), VISIT.replace("{", "{\"placeId\":2,"),
                VISIT.replace("{", "{\"latitude\":33,"), VISIT.replace("카페 먼저", "a".repeat(501)))) {
            assertInvalid(ANSWER.formatted(visit));
        }
        for (String text : List.of("garbage", "null", "{}", ANSWER.formatted(VISIT) + "{}",
                ANSWER.formatted(VISIT).replace("\"여행\"", "123"),
                ANSWER.formatted(VISIT).replace("\"카페 먼저\"", "true"),
                ANSWER.formatted(VISIT).replace("가까운 순서", "   "),
                ANSWER.formatted(VISIT).replace("가까운 순서", "🌴".repeat(16384)),
                ANSWER.formatted(VISIT.replace("visitOrder\":1", "visitOrder\":2") + ","
                        + VISIT.replace("placeId\":1", "placeId\":2")),
                ANSWER.formatted(VISIT).replace("여행", "🌴".repeat(101)))) {
            assertInvalid(text);
        }
    }

    @Test
    void validatesCoordinatesFromTheServer() {
        for (var plan : List.of(plan(91, 126), plan(33, -181), plan(null, 126))) {
            assertThatThrownBy(() -> ItineraryOutput.parse(ANSWER.formatted(VISIT), plan))
                    .isInstanceOf(BusinessException.class);
        }
    }

    private void assertInvalid(String text) {
        assertThatThrownBy(() -> ItineraryOutput.parse(text, plan(33, 126))).isInstanceOf(RuntimeException.class);
    }

    private PlanResponse plan(Integer latitude, int longitude) {
        var one = new PlanPlace(1L, "A", "CAFE", null, latitude == null ? null : BigDecimal.valueOf(latitude),
                BigDecimal.valueOf(longitude), null, null);
        var two = new PlanPlace(2L, "B", "CAFE", null, BigDecimal.ONE, BigDecimal.ONE, 1, 1);
        LocalDate start = LocalDate.of(2026, 12, 1);
        return new PlanResponse(10L, start, start.plusDays(1), 2, 1, List.of(one),
                List.of(new PlanResponse.Day(1, start, List.of(two))));
    }
}
