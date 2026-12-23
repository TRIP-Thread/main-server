package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.dto.GeneratedItinerary;
import com.tripthread.domain.ai.dto.GeneratedItinerary.Visit;
import com.tripthread.domain.ai.optimization.RouteOptimizer;
import com.tripthread.domain.ai.optimization.RouteOptimizer.Stop;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 검증을 통과한 신규 추천안에만 적용한다. 날짜와 장소 선택은 모델의 결과를 유지한다. */
final class ItineraryRouteRefiner {

    // 동선 단축만을 명시한 짧은 요청 전체가 일치해야 한다. 다른 선호가 섞이면 원래 순서를 지킨다.
    private static final Pattern DISTANCE_ONLY = Pattern.compile(
            "(?:동선|이동거리|이동동선)(?:을|를|이|가|은|는)?(?:최대한)?"
                    + "(?:무리없게|짧게|최소화|효율적으로|줄여)(?:짜|해|계획해|구성해)?(?:줘|줘요|주세요)?[.!]?");

    private ItineraryRouteRefiner() {}

    static boolean needsInterpretation(GenerationRun run) {
        String prompt = run.prompt() == null ? "" : run.prompt().replaceAll("\\s+", "");
        return !prompt.isBlank() && !DISTANCE_ONLY.matcher(prompt).matches();
    }

    static GeneratedItinerary refine(GeneratedItinerary original, GenerationRun run) {
        if (run.baseId() != null || needsInterpretation(run)) {
            return original;
        }
        Map<Long, PlanPlace> places = GenerationRun.places(run.plan())
                .collect(Collectors.toMap(PlanPlace::placeId, Function.identity()));
        var days = original.visits().stream()
                .collect(Collectors.groupingBy(Visit::dayNumber, TreeMap::new, Collectors.toList()));
        List<Visit> visits = new ArrayList<>();
        boolean changed = false;
        for (var entry : days.entrySet()) {
            run.remaining();
            List<Visit> day = entry.getValue();
            List<Stop> stops = day.stream().map(v -> toStop(places.get(v.placeId()))).toList();
            if (stops.size() < 3 || stops.stream().anyMatch(s -> s.latitude() == 0 && s.longitude() == 0)) {
                visits.addAll(day);
                continue;
            }
            List<Stop> route = RouteOptimizer.optimize(stops, false, false);
            if (route.equals(stops)) {
                visits.addAll(day);
                continue;
            }
            changed = true;
            // 이전 순서를 언급하는 모델 설명을 그대로 노출하지 않는다.
            for (int i = 0; i < route.size(); i++) {
                String reason = i == 0 ? "이날 방문지 사이의 직선거리 합을 줄이기 위해 이곳부터 출발합니다."
                        : legReason(route.get(i - 1), route.get(i));
                visits.add(new Visit(route.get(i).placeId(), entry.getKey(), i + 1, reason));
            }
        }
        if (!changed) {
            return original;
        }
        var result = new GeneratedItinerary("하루 동선을 줄인 " + visits.size() + "곳 여행",
                "AI가 추천한 날짜별 장소를 유지하면서 같은 날 방문지 사이의 직선거리 합이 줄어드는 순서로 조정했습니다. "
                        + "실제 도로 거리와 이동 시간은 다를 수 있습니다.", List.copyOf(visits));
        return ItineraryOutput.validate(result, run.plan());
    }

    private static Stop toStop(PlanPlace place) {
        return new Stop(place.placeId(), place.latitude().doubleValue(), place.longitude().doubleValue());
    }

    private static String legReason(Stop from, Stop to) {
        double km = RouteOptimizer.distanceKm(List.of(from, to));
        String distance = km < 0.1 ? "100m 미만" : String.format(Locale.ROOT, "약 %.1fkm", km);
        return "직전 방문지에서 이곳까지 직선거리는 " + distance + "입니다.";
    }
}
