package com.tripthread.domain.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripthread.domain.ai.dto.GeneratedItinerary;
import com.tripthread.domain.ai.dto.GeneratedItinerary.Visit;
import com.tripthread.domain.ai.service.ConstrainedSchedule.Slot;
import com.tripthread.domain.ai.service.ItineraryConstraints.Rule;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ConstrainedScheduleTest {

    @Test
    void satisfiesEveryRuleInEachPreferenceCase() {
        var plan = plan(9, 3);
        for (var preference : PreferenceCases.all()) {
            var slots = ConstrainedSchedule.propose(preference.expected(), plan);
            assertThat(slots).as(preference.id()).isNotEmpty();
            assertThat(slots).extracting(Slot::placeId).doesNotHaveDuplicates();
            assertThat(ItineraryConstraints.violations(preference.expected(), generated(slots), plan))
                    .as(preference.id()).isEmpty();
            for (int day = 1; day <= plan.totalDays(); day++) {
                int dayNumber = day;
                var orders = slots.stream().filter(slot -> slot.dayNumber() == dayNumber).map(Slot::visitOrder).toList();
                assertThat(orders).containsExactlyElementsOf(IntStream.rangeClosed(1, orders.size()).boxed().toList());
            }
        }
    }

    @Test
    void maximizesVisitsAcrossDatesAndOmitsPlacesThatDoNotFit() {
        var plan = plan(9, 3);
        var rules = List.of(
                new Rule("FREE_DAY", 2, null, null, null, null),
                new Rule("MAX_VISITS", null, null, null, null, 3),
                new Rule("MAX_CATEGORY", null, null, null, "CAFE", 0),
                new Rule("BEFORE", null, 7L, 1L, null, null),
                new Rule("INCLUDE", 3, 1L, null, null, null),
                new Rule("EXCLUDE", 3, 7L, null, null, null));

        var slots = ConstrainedSchedule.propose(rules, plan);

        assertThat(slots).hasSize(6);
        assertThat(slots).allMatch(slot -> slot.dayNumber() == 1 || slot.dayNumber() == 3);
        assertThat(ItineraryConstraints.violations(rules, generated(slots), plan)).isEmpty();
    }

    @Test
    void detectsConflictingOrderAndEmptyDayMinimum() {
        var plan = plan(9, 3);
        var cycle = List.of(
                new Rule("BEFORE", null, 1L, 2L, null, null),
                new Rule("BEFORE", null, 2L, 1L, null, null));
        var impossibleMinimum = List.of(
                new Rule("FREE_DAY", 2, null, null, null, null),
                new Rule("MIN_VISITS", null, null, null, null, 1));

        assertThat(ConstrainedSchedule.propose(cycle, plan)).isEmpty();
        assertThat(ConstrainedSchedule.propose(impossibleMinimum, plan)).isEmpty();
    }

    @Test
    void accommodatesTheLargestSupportedTrip() {
        var plan = plan(12, 5);
        var rules = List.of(new Rule("MAX_VISITS", null, null, null, null, 3));

        var slots = ConstrainedSchedule.propose(rules, plan);

        assertThat(slots).hasSize(12);
        assertThat(slots).extracting(Slot::placeId).doesNotHaveDuplicates();
        assertThat(ItineraryConstraints.violations(rules, generated(slots), plan)).isEmpty();
    }

    @Test
    void optimizesIntraDayDistanceAndWeatherPlacementTogether() {
        var start = LocalDate.of(2027, 1, 8);
        var places = List.of(
                new PlanPlace(1L, "가문이오름", "ATTRACTION", null, new BigDecimal("33.4018"), new BigDecimal("126.6876"), null, null),
                new PlanPlace(2L, "가세오름", "ATTRACTION", null, new BigDecimal("33.3931"), new BigDecimal("126.7231"), null, null),
                new PlanPlace(3L, "가시오름", "ATTRACTION", null, new BigDecimal("33.2470"), new BigDecimal("126.2430"), null, null),
                new PlanPlace(4L, "감따남", "CAFE", null, new BigDecimal("33.2620"), new BigDecimal("126.4945"), null, null),
                new PlanPlace(5L, "나비정원", "CAFE", null, new BigDecimal("33.2204"), new BigDecimal("126.2493"), null, null),
                new PlanPlace(6L, "날쌘카페 제주그림카페점", "CAFE", null, new BigDecimal("33.3043"), new BigDecimal("126.2998"), null, null)
        );
        var plan = new PlanResponse(1L, start, start.plusDays(1), 2, 1, places, List.of());
        var rules = List.of(
                new Rule("PREFER_OUTDOOR", 1, null, null, null, null),
                new Rule("PREFER_INDOOR", 2, null, null, null, null),
                new Rule("MAX_VISITS", null, null, null, null, 3),
                new Rule("FIRST", 1, 1L, null, null, null)
        );
        var weather = List.of(
                new TripWeatherProvider.DailyWeather(1, start, "CLEAR", "맑음", 6.0, 14.0, 10),
                new TripWeatherProvider.DailyWeather(2, start.plusDays(1), "RAIN", "비", 5.0, 11.0, 85)
        );

        var slots = ConstrainedSchedule.propose(rules, plan, Map.of(), weather);

        assertThat(slots).hasSize(6);
        assertThat(ItineraryConstraints.violations(rules, generated(slots), plan)).isEmpty();
        var day1 = slots.stream().filter(s -> s.dayNumber() == 1).map(Slot::placeId).toList();
        var day2 = slots.stream().filter(s -> s.dayNumber() == 2).map(Slot::placeId).toList();
        // 1일차: 맑은 날 야외 오름 3곳을 최단거리 순서(1 -> 2 -> 3)로 배치
        assertThat(day1).containsExactly(1L, 2L, 3L);
        // 2일차: 비 오는 날 실내 카페 3곳만 배치하고 동선 최소화
        assertThat(day2).containsExactlyInAnyOrder(4L, 5L, 6L);
    }

    @Test
    void satisfiesEveryMultiConditionScenarioWithWeatherAndDistance() {
        var plan = plan(9, 3);
        var environments = PlaceContextEnricher.environments(plan, MultiConditionCases.placeContexts());
        for (var scenario : MultiConditionCases.all()) {
            var slots = ConstrainedSchedule.propose(scenario.expected(), plan, environments, scenario.weather());
            assertThat(slots).as(scenario.id()).isNotEmpty();
            assertThat(ItineraryConstraints.violations(scenario.expected(), generated(slots), plan, environments))
                    .as(scenario.id()).isEmpty();
        }
    }

    @Test
    void skipsEmptyConstraintsLargePlansAndInterruptedCalls() {
        var rules = List.of(new Rule("INCLUDE", null, 1L, null, null, null));

        assertThat(ConstrainedSchedule.propose(List.of(), plan(9, 3))).isEmpty();
        assertThat(ConstrainedSchedule.propose(rules, plan(13, 3))).isEmpty();
        assertThat(ConstrainedSchedule.propose(rules, plan(9, 6))).isEmpty();
        Thread.currentThread().interrupt();
        try {
            assertThat(ConstrainedSchedule.propose(rules, plan(9, 3))).isEmpty();
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    private static GeneratedItinerary generated(List<Slot> slots) {
        return new GeneratedItinerary("일정", "장소 방문", slots.stream()
                .map(slot -> new Visit(slot.placeId(), slot.dayNumber(), slot.visitOrder(), "장소 방문")).toList());
    }

    private static PlanResponse plan(int placeCount, int days) {
        var start = LocalDate.of(2026, 12, 1);
        var candidates = IntStream.rangeClosed(2, placeCount).mapToObj(id -> place(id, null)).toList();
        return new PlanResponse(1L, start, start.plusDays(days - 1), days, 1, candidates,
                List.of(new PlanResponse.Day(1, start, List.of(place(1, 1)))));
    }

    private static PlanPlace place(long id, Integer day) {
        String category = id == 6 || id == 8 || id == 9 ? "CAFE" : "ATTRACTION";
        return new PlanPlace(id, "장소 " + id, category, null, BigDecimal.valueOf(33), BigDecimal.valueOf(126),
                day, day);
    }
}
