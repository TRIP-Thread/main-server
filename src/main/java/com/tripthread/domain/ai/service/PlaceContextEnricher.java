package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.optimization.RouteOptimizer;
import com.tripthread.domain.ai.optimization.RouteOptimizer.Stop;
import com.tripthread.domain.place.dto.PlaceItineraryContext;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * 등록 장소의 좌표, 카테고리, 설명 및 AI 요약을 바탕으로
 * 실내/야외 속성, 분위기 요약, 인접 장소 거리(km) 정보를 계산한다.
 */
final class PlaceContextEnricher {

    static final String INDOOR = "INDOOR";
    static final String OUTDOOR = "OUTDOOR";
    static final String MIXED = "MIXED";

    private static final int MAX_NEARBY = 4;
    private static final int MAX_ATMOSPHERE_CHARS = 180;

    private static final List<String> INDOOR_KEYWORDS = List.of(
            "실내", "박물관", "미술관", "전시", "갤러리", "아쿠아리움", "공방", "스파", "온천", "찜질",
            "기념관", "과학관", "도서관", "서점", "극장", "공연", "뮤지엄", "온실", "하우스", "카페",
            "식당", "레스토랑", "베이커리", "브런치", "라운지", "티하우스", "디저트"
    );

    private static final List<String> OUTDOOR_KEYWORDS = List.of(
            "오름", "해변", "해수욕장", "공원", "숲", "산", "폭포", "밭", "농장", "둘레길",
            "올레", "트레킹", "풍력", "전망대", "항", "포구", "섬", "곶자왈", "계곡", "바다",
            "해안", "목장", "정원", "야외", "산책로", "수목원", "화원"
    );

    private PlaceContextEnricher() {}

    record NearbyDistance(long placeId, double distanceKm) {}

    record PlaceProfile(
            long placeId,
            String environment,
            String atmosphere,
            List<NearbyDistance> nearbyDistances
    ) {}

    static Map<Long, PlaceProfile> buildProfiles(
            PlanResponse plan,
            Map<Long, PlaceItineraryContext> contexts,
            UnaryOperator<String> redactor) {
        List<PlanPlace> places = GenerationRun.places(plan).toList();
        Map<Long, PlaceProfile> profiles = new LinkedHashMap<>();
        for (PlanPlace place : places) {
            PlaceItineraryContext ctx = contexts == null ? null : contexts.get(place.placeId());
            String environment = classifyEnvironment(place, ctx);
            String atmosphere = extractAtmosphere(ctx, redactor);
            List<NearbyDistance> nearby = nearestPlaces(place, places);
            profiles.put(place.placeId(), new PlaceProfile(place.placeId(), environment, atmosphere, nearby));
        }
        return Map.copyOf(profiles);
    }

    static Map<Long, String> environments(PlanResponse plan, Map<Long, PlaceItineraryContext> contexts) {
        Map<Long, String> map = new LinkedHashMap<>();
        GenerationRun.places(plan).forEach(place -> {
            PlaceItineraryContext ctx = contexts == null ? null : contexts.get(place.placeId());
            map.put(place.placeId(), classifyEnvironment(place, ctx));
        });
        return Map.copyOf(map);
    }

    static String classifyEnvironment(PlanPlace place, PlaceItineraryContext ctx) {
        if ("CAFE".equals(place.category()) || "RESTAURANT".equals(place.category())) {
            return INDOOR;
        }
        StringBuilder text = new StringBuilder();
        if (place.name() != null) {
            text.append(place.name()).append(' ');
        }
        if (ctx != null) {
            if (ctx.aiSummary() != null) {
                text.append(ctx.aiSummary()).append(' ');
            }
            if (ctx.description() != null) {
                text.append(ctx.description());
            }
        }
        String merged = text.toString();
        boolean indoor = containsAny(merged, INDOOR_KEYWORDS);
        boolean outdoor = containsAny(merged, OUTDOOR_KEYWORDS);
        if (indoor && !outdoor) {
            return INDOOR;
        }
        if (indoor && outdoor) {
            if (merged.contains("실내") || merged.contains("박물관") || merged.contains("미술관")
                    || merged.contains("아쿠아리움") || merged.contains("온실")) {
                return INDOOR;
            }
            return MIXED;
        }
        return OUTDOOR;
    }

    static boolean isIndoorFriendly(String environment) {
        return INDOOR.equals(environment) || MIXED.equals(environment);
    }

    static boolean isOutdoorFriendly(String environment) {
        return OUTDOOR.equals(environment) || MIXED.equals(environment);
    }

    private static String extractAtmosphere(PlaceItineraryContext ctx, UnaryOperator<String> redactor) {
        if (ctx == null) {
            return null;
        }
        String raw = notBlank(ctx.aiSummary()) ? ctx.aiSummary()
                : (notBlank(ctx.description()) ? ctx.description() : null);
        if (raw == null) {
            return null;
        }
        String cleaned = redactor.apply(raw.replaceAll("\\s+", " ").trim());
        if (cleaned.length() > MAX_ATMOSPHERE_CHARS) {
            return cleaned.substring(0, MAX_ATMOSPHERE_CHARS) + "...";
        }
        return cleaned;
    }

    private static List<NearbyDistance> nearestPlaces(PlanPlace origin, List<PlanPlace> all) {
        if (!hasUsableCoordinate(origin)) {
            return List.of();
        }
        Stop from = toStop(origin);
        List<NearbyDistance> distances = new ArrayList<>();
        for (PlanPlace other : all) {
            if (other.placeId().equals(origin.placeId()) || !hasUsableCoordinate(other)) {
                continue;
            }
            double km = RouteOptimizer.distanceKm(List.of(from, toStop(other)));
            distances.add(new NearbyDistance(other.placeId(), Math.round(km * 10.0) / 10.0));
        }
        distances.sort(Comparator.comparingDouble(NearbyDistance::distanceKm)
                .thenComparingLong(NearbyDistance::placeId));
        return List.copyOf(distances.subList(0, Math.min(MAX_NEARBY, distances.size())));
    }

    static boolean hasUsableCoordinate(PlanPlace place) {
        return place.latitude() != null && place.longitude() != null
                && (place.latitude().doubleValue() != 0.0 || place.longitude().doubleValue() != 0.0);
    }

    static Stop toStop(PlanPlace place) {
        return new Stop(place.placeId(), place.latitude().doubleValue(), place.longitude().doubleValue());
    }

    private static boolean containsAny(String text, List<String> keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
