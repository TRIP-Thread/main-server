package com.tripthread.domain.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.tripthread.domain.ai.dto.GeneratedItinerary;
import com.tripthread.domain.ai.dto.GeneratedItinerary.Visit;
import com.tripthread.domain.ai.service.ItineraryConstraints.Rule;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class ItineraryConstraintsTest {

    private static final GeneratedItinerary RESULT = new GeneratedItinerary("Trip", "Reason", List.of(
            new Visit(2L, 2, 1, "Attraction"), new Visit(1L, 1, 1, "Cafe"), new Visit(4L, 1, 2, "Restaurant")));

    @Test
    void appliesPlaceRulesToTheGeneratedDaysAndOrders() {
        List<Rule> rules = List.of(
                placeRule("INCLUDE", null, 1),
                placeRule("INCLUDE", 1, 2),
                placeRule("INCLUDE", null, 3),
                placeRule("EXCLUDE", null, 3),
                placeRule("EXCLUDE", 1, 2),
                placeRule("EXCLUDE", null, 2),
                placeRule("FIRST", 1, 1),
                placeRule("FIRST", 1, 4),
                placeRule("LAST", 1, 4),
                placeRule("LAST", 1, 2),
                placeRule("FIRST", 3, 1),
                placeRule("LAST", 3, 1)
        );

        assertThat(ItineraryConstraints.violations(rules, RESULT, plan(3)))
                .containsExactly(1, 2, 5, 7, 9, 10, 11);
    }

    @Test
    void beforeRequiresBothVisitsAndUsesDayThenVisitOrder() {
        List<Rule> rules = List.of(
                new Rule("BEFORE", 1, 1L, 4L, null, null),
                new Rule("BEFORE", null, 4L, 2L, null, null),
                new Rule("BEFORE", 1, 4L, 2L, null, null),
                new Rule("BEFORE", null, 2L, 1L, null, null),
                new Rule("BEFORE", null, 1L, 3L, null, null),
                new Rule("BEFORE", null, 3L, 1L, null, null),
                new Rule("BEFORE", 1, 4L, 1L, null, null),
                new Rule("BEFORE", null, 1L, 1L, null, null)
        );

        assertThat(ItineraryConstraints.violations(rules, RESULT, plan(3))).containsExactly(2, 3, 4, 5, 6, 7);
    }

    @Test
    void checksVisitAndCategoryCountsIncludingEmptyDays() {
        List<Rule> rules = List.of(
                countRule("MAX_VISITS", null, null, 2),
                countRule("MAX_VISITS", null, null, 1),
                countRule("MIN_VISITS", null, null, 1),
                countRule("MIN_VISITS", null, null, 0),
                countRule("MIN_VISITS", 2, null, 1),
                countRule("MIN_VISITS", 3, null, 1),
                countRule("MAX_VISITS", 3, null, 0),
                new Rule("FREE_DAY", 3, null, null, null, null),
                new Rule("FREE_DAY", 1, null, null, null, null),
                countRule("MIN_CATEGORY", 1, "RESTAURANT", 1),
                countRule("MIN_CATEGORY", 2, "RESTAURANT", 1),
                countRule("MAX_CATEGORY", null, "CAFE", 0),
                countRule("MAX_CATEGORY", null, "CAFE", 1),
                countRule("MIN_CATEGORY", null, "CAFE", 0),
                countRule("MIN_CATEGORY", null, "CAFE", 1),
                countRule("MAX_CATEGORY", 3, "CAFE", 0),
                countRule("MIN_CATEGORY", 3, "CAFE", 1)
        );

        assertThat(ItineraryConstraints.violations(rules, RESULT, plan(3)))
                .containsExactly(1, 2, 5, 8, 10, 11, 14, 16);
        assertThat(ItineraryConstraints.violations(List.of(
                countRule("MIN_VISITS", null, null, 1),
                countRule("MIN_CATEGORY", null, "CAFE", 1)
        ), RESULT, plan(2))).containsExactly(1);
    }

    @Test
    void checksLongTripsUsingOnlyDaysWithVisits() {
        long totalDays = (long) Integer.MAX_VALUE + 1;
        List<Rule> rules = List.of(
                countRule("MAX_VISITS", null, null, 2),
                countRule("MIN_VISITS", null, null, 1),
                countRule("MAX_CATEGORY", null, "CAFE", 1),
                countRule("MIN_CATEGORY", null, "RESTAURANT", 1),
                new Rule("FREE_DAY", Integer.MAX_VALUE, null, null, null, null)
        );

        assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
                assertThat(ItineraryConstraints.violations(rules, RESULT, plan(totalDays))).containsExactly(1, 3));
    }

    @Test
    void rejectsUnknownRulesInvalidFieldsDaysAndPlaceIds() {
        List<Rule> malformed = List.of(
                new Rule(null, null, 1L, null, null, null),
                placeRule("include", null, 1),
                new Rule("INCLUDE", null, null, null, null, null),
                new Rule("EXCLUDE", null, 1L, 2L, null, null),
                new Rule("INCLUDE", null, 1L, null, null, 0),
                placeRule("EXCLUDE", null, 99),
                placeRule("FIRST", null, 1),
                placeRule("LAST", 0, 1),
                placeRule("INCLUDE", 4, 1),
                new Rule("BEFORE", null, 1L, null, null, null),
                new Rule("BEFORE", null, 1L, 99L, null, null),
                new Rule("MIN_VISITS", null, 1L, null, null, 1),
                new Rule("MAX_VISITS", null, null, null, "CAFE", 1),
                new Rule("MAX_VISITS", null, null, null, null, null),
                countRule("MIN_VISITS", null, null, -1),
                countRule("MAX_CATEGORY", null, "cafe", 1),
                countRule("MIN_CATEGORY", null, null, 1),
                new Rule("MAX_CATEGORY", null, null, 2L, "CAFE", 1),
                new Rule("FREE_DAY", null, null, null, null, null),
                new Rule("FREE_DAY", 3, null, null, null, 0)
        );

        for (Rule rule : malformed) {
            assertInvalid(List.of(placeRule("INCLUDE", null, 3), rule));
        }
        assertInvalid(null);
        assertInvalid(Collections.singletonList(null));
    }

    @Test
    void checksIndoorAndOutdoorWeatherPreferences() {
        List<Rule> rules = List.of(
                new Rule("PREFER_INDOOR", 1, null, null, null, null),
                new Rule("PREFER_OUTDOOR", 2, null, null, null, null),
                new Rule("PREFER_INDOOR", 2, null, null, null, null),
                new Rule("PREFER_OUTDOOR", 1, null, null, null, null),
                new Rule("PREFER_INDOOR", 3, null, null, null, null)
        );

        assertThat(ItineraryConstraints.violations(rules, RESULT, plan(3)))
                .containsExactly(2, 3, 4);
    }

    @Test
    void acceptsUpToTwentyFourRules() {
        Rule freeDay = new Rule("FREE_DAY", 3, null, null, null, null);

        assertThat(ItineraryConstraints.violations(List.of(), RESULT, plan(3))).isEmpty();
        assertThat(ItineraryConstraints.violations(Collections.nCopies(24, freeDay), RESULT, plan(3))).isEmpty();
        assertInvalid(Collections.nCopies(25, freeDay));
    }

    private static void assertInvalid(List<Rule> rules) {
        assertThatThrownBy(() -> ItineraryConstraints.violations(rules, RESULT, plan(3)))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.AI_GENERATION_FAILED));
    }

    private static Rule placeRule(String type, Integer day, long placeId) {
        return new Rule(type, day, placeId, null, null, null);
    }

    private static Rule countRule(String type, Integer day, String category, int count) {
        return new Rule(type, day, null, null, category, count);
    }

    private static PlanResponse plan(long totalDays) {
        LocalDate start = LocalDate.of(2026, 12, 1);
        var cafe = new PlanPlace(1L, "Cafe", "CAFE", null, BigDecimal.ONE, BigDecimal.ONE, null, null);
        var attraction = new PlanPlace(2L, "Attraction", "ATTRACTION", null, BigDecimal.ONE, BigDecimal.ONE, 1, 1);
        var unvisited = new PlanPlace(3L, "Unvisited", "RESTAURANT", null, BigDecimal.ONE, BigDecimal.ONE, null, null);
        var restaurant = new PlanPlace(4L, "Restaurant", "RESTAURANT", null, BigDecimal.ONE, BigDecimal.ONE, null, null);
        return new PlanResponse(10L, start, start.plusDays(totalDays - 1), totalDays, 1,
                List.of(cafe, unvisited, restaurant), List.of(new PlanResponse.Day(1, start, List.of(attraction))));
    }
}
