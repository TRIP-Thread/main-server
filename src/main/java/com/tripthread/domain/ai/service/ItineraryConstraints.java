package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.dto.GeneratedItinerary;
import com.tripthread.domain.ai.dto.GeneratedItinerary.Visit;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

final class ItineraryConstraints {

    private static final int MAX_RULES = 24;
    private static final Set<String> CATEGORIES = Set.of("ATTRACTION", "CAFE", "RESTAURANT");
    private static final Comparator<Visit> TRAVEL_ORDER = Comparator.comparingInt(Visit::dayNumber)
            .thenComparingInt(Visit::visitOrder);

    private ItineraryConstraints() {}

    record Rule(String type, Integer day, Long placeId, Long otherPlaceId, String category, Integer count) {}

    static void validate(List<Rule> rules, PlanResponse plan) {
        require(rules != null && rules.size() <= MAX_RULES);
        var ids = GenerationRun.places(plan).map(PlanPlace::placeId).collect(Collectors.toSet());
        rules.forEach(rule -> validateRule(rule, plan.totalDays(), ids));
    }

    static List<Integer> violations(List<Rule> rules, GeneratedItinerary result, PlanResponse plan) {
        return violations(rules, result, plan, Map.of());
    }

    static List<Integer> violations(
            List<Rule> rules,
            GeneratedItinerary result,
            PlanResponse plan,
            Map<Long, String> environments) {
        require(rules != null && rules.size() <= MAX_RULES);
        if (rules.isEmpty()) {
            return List.of();
        }

        Map<Long, PlanPlace> registeredPlaces = GenerationRun.places(plan)
                .collect(Collectors.toMap(PlanPlace::placeId, Function.identity()));
        Map<Long, Visit> visitsByPlace = new HashMap<>();
        Map<Integer, List<Visit>> visitsByDay = new HashMap<>();
        for (Visit visit : result.visits()) {
            visitsByPlace.put(visit.placeId(), visit);
            visitsByDay.computeIfAbsent(visit.dayNumber(), day -> new ArrayList<>()).add(visit);
        }

        List<Integer> violations = new ArrayList<>();
        for (int index = 0; index < rules.size(); index++) {
            Rule rule = rules.get(index);
            validateRule(rule, plan.totalDays(), registeredPlaces.keySet());
            if (!satisfied(rule, plan.totalDays(), registeredPlaces, environments, visitsByPlace, visitsByDay)) {
                violations.add(index);
            }
        }
        return violations;
    }

    private static void validateRule(Rule rule, long totalDays, Set<Long> registeredIds) {
        require(rule != null && rule.type() != null);
        require(rule.day() == null || (rule.day() >= 1 && rule.day() <= totalDays));
        require(rule.placeId() == null || registeredIds.contains(rule.placeId()));
        require(rule.otherPlaceId() == null || registeredIds.contains(rule.otherPlaceId()));
        require(rule.count() == null || rule.count() >= 0);

        boolean hasDay = rule.day() != null;
        boolean hasPlace = rule.placeId() != null;
        boolean hasOtherPlace = rule.otherPlaceId() != null;
        boolean hasCategory = rule.category() != null;
        boolean hasCount = rule.count() != null;
        require(switch (rule.type()) {
            case "INCLUDE", "EXCLUDE" -> hasPlace && !hasOtherPlace && !hasCategory && !hasCount;
            case "FIRST", "LAST" -> hasDay && hasPlace && !hasOtherPlace && !hasCategory && !hasCount;
            case "BEFORE" -> hasPlace && hasOtherPlace && !hasCategory && !hasCount;
            case "MAX_VISITS", "MIN_VISITS" -> !hasPlace && !hasOtherPlace && !hasCategory && hasCount;
            case "MIN_CATEGORY", "MAX_CATEGORY" -> !hasPlace && !hasOtherPlace && hasCategory
                    && CATEGORIES.contains(rule.category()) && hasCount;
            case "FREE_DAY" -> hasDay && !hasPlace && !hasOtherPlace && !hasCategory && !hasCount;
            case "PREFER_INDOOR", "PREFER_OUTDOOR" -> !hasPlace && !hasOtherPlace && !hasCategory && !hasCount;
            default -> false;
        });
    }

    private static boolean satisfied(
            Rule rule,
            long totalDays,
            Map<Long, PlanPlace> registeredPlaces,
            Map<Long, String> environments,
            Map<Long, Visit> visitsByPlace,
            Map<Integer, List<Visit>> visitsByDay) {
        Visit visit = visitsByPlace.get(rule.placeId());
        List<Visit> dayVisits = visitsByDay.getOrDefault(rule.day(), List.of());
        return switch (rule.type()) {
            case "INCLUDE" -> visitsOnDay(visit, rule.day());
            case "EXCLUDE" -> !visitsOnDay(visit, rule.day());
            case "FIRST" -> Objects.equals(rule.placeId(),
                    dayVisits.stream().min(TRAVEL_ORDER).map(Visit::placeId).orElse(null));
            case "LAST" -> Objects.equals(rule.placeId(),
                    dayVisits.stream().max(TRAVEL_ORDER).map(Visit::placeId).orElse(null));
            case "BEFORE" -> {
                Visit other = visitsByPlace.get(rule.otherPlaceId());
                yield visitsOnDay(visit, rule.day()) && visitsOnDay(other, rule.day())
                        && TRAVEL_ORDER.compare(visit, other) < 0;
            }
            case "MAX_VISITS", "MAX_CATEGORY" -> satisfiesCount(rule, totalDays, registeredPlaces, visitsByDay, false);
            case "MIN_VISITS", "MIN_CATEGORY" -> satisfiesCount(rule, totalDays, registeredPlaces, visitsByDay, true);
            case "FREE_DAY" -> dayVisits.isEmpty();
            case "PREFER_INDOOR" -> satisfiesEnvironment(rule, registeredPlaces, environments, visitsByDay, true);
            case "PREFER_OUTDOOR" -> satisfiesEnvironment(rule, registeredPlaces, environments, visitsByDay, false);
            default -> throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
        };
    }

    private static boolean satisfiesEnvironment(
            Rule rule,
            Map<Long, PlanPlace> registeredPlaces,
            Map<Long, String> environments,
            Map<Integer, List<Visit>> visitsByDay,
            boolean preferIndoor) {
        if (rule.day() != null) {
            List<Visit> visits = visitsByDay.getOrDefault(rule.day(), List.of());
            return !visits.isEmpty() && satisfiesDayEnvironment(visits, registeredPlaces, environments, preferIndoor);
        }
        return !visitsByDay.isEmpty() && visitsByDay.values().stream()
                .allMatch(visits -> satisfiesDayEnvironment(visits, registeredPlaces, environments, preferIndoor));
    }

    private static boolean satisfiesDayEnvironment(
            List<Visit> visits,
            Map<Long, PlanPlace> registeredPlaces,
            Map<Long, String> environments,
            boolean preferIndoor) {
        long preferred = 0;
        long opposite = 0;
        for (Visit visit : visits) {
            String env = resolveEnvironment(visit.placeId(), registeredPlaces, environments);
            if (preferIndoor) {
                if (PlaceContextEnricher.isIndoorFriendly(env)) {
                    preferred++;
                } else {
                    opposite++;
                }
            } else {
                if (PlaceContextEnricher.isOutdoorFriendly(env)) {
                    preferred++;
                } else {
                    opposite++;
                }
            }
        }
        return preferred > opposite;
    }

    private static String resolveEnvironment(
            Long placeId,
            Map<Long, PlanPlace> registeredPlaces,
            Map<Long, String> environments) {
        if (environments != null && environments.containsKey(placeId)) {
            return environments.get(placeId);
        }
        return PlaceContextEnricher.classifyEnvironment(registeredPlaces.get(placeId), null);
    }

    private static boolean visitsOnDay(Visit visit, Integer day) {
        return visit != null && (day == null || visit.dayNumber() == day);
    }

    private static boolean satisfiesCount(Rule rule, long totalDays, Map<Long, PlanPlace> registeredPlaces,
            Map<Integer, List<Visit>> visitsByDay, boolean minimum) {
        if (rule.day() != null) {
            return satisfiesCount(rule, registeredPlaces, visitsByDay.getOrDefault(rule.day(), List.of()), minimum);
        }
        // Days with no visits contribute zero to every count.
        if (minimum && rule.count() > 0 && visitsByDay.size() < totalDays) {
            return false;
        }
        return visitsByDay.values().stream().allMatch(visits -> satisfiesCount(rule, registeredPlaces, visits, minimum));
    }

    private static boolean satisfiesCount(Rule rule, Map<Long, PlanPlace> registeredPlaces, List<Visit> visits,
            boolean minimum) {
        long count = rule.category() == null ? visits.size() : visits.stream()
                .filter(visit -> rule.category().equals(registeredPlaces.get(visit.placeId()).category()))
                .count();
        return minimum ? count >= rule.count() : count <= rule.count();
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
        }
    }
}
