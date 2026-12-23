package com.tripthread.domain.plan.service;

import com.tripthread.domain.plan.client.KakaoRouteClient;
import com.tripthread.domain.plan.dto.response.DayRouteResponse;
import com.tripthread.domain.plan.dto.response.DayRouteResponse.Leg;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletionException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DayRouteServiceImpl implements DayRouteService {

    private final PlanService planService;
    private final TripService tripService;
    private final KakaoRouteClient client;
    private final Map<RouteKey, CompletableFuture<List<Leg>>> pending = new ConcurrentHashMap<>();

    @Override
    public DayRouteResponse getDayRoute(Long tripId, Long userId, int dayNumber, long expectedVersion) {
        PlanResponse plan = planService.getPlan(tripId, userId);
        if (expectedVersion < 0) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }
        checkVersion(expectedVersion, plan.planningVersion());
        if (dayNumber < 1 || dayNumber > plan.totalDays()) {
            throw new BusinessException(ErrorCode.PLAN_INVALID_DAY_NUMBER);
        }

        List<PlanPlace> places = plan.days().get(dayNumber - 1).places();
        if (places.size() < 2 || places.size() > 32 || !places.stream().allMatch(this::hasCoordinates)) {
            throw new BusinessException(ErrorCode.PLAN_ROUTE_UNSUPPORTED);
        }

        // getPlan의 읽기 트랜잭션이 끝난 시점에 호출하고, 응답 직전 멤버십과 버전을 재확인한다.
        List<Leg> legs = loadLegs(new RouteKey(tripId, dayNumber, expectedVersion), places);
        checkVersion(expectedVersion, tripService.requireActiveMember(tripId, userId).getPlanningVersion());
        return new DayRouteResponse(expectedVersion, dayNumber,
                legs.stream().mapToLong(Leg::distanceMeters).sum(),
                legs.stream().mapToLong(Leg::durationSeconds).sum(), legs);
    }

    private List<Leg> loadLegs(RouteKey key, List<PlanPlace> places) {
        CompletableFuture<List<Leg>> request = new CompletableFuture<>();
        CompletableFuture<List<Leg>> existing = pending.putIfAbsent(key, request);
        if (existing != null) {
            try {
                return existing.join();
            } catch (CompletionException exception) {
                throw new BusinessException(ErrorCode.PLAN_ROUTE_UNAVAILABLE);
            }
        }
        try {
            List<Leg> legs = client.fetch(places);
            request.complete(legs);
            return legs;
        } catch (RuntimeException | Error exception) {
            request.completeExceptionally(exception);
            throw exception;
        } finally {
            pending.remove(key, request);
        }
    }

    private void checkVersion(long expected, long current) {
        if (current != expected) {
            throw new BusinessException(ErrorCode.PLAN_VERSION_CONFLICT, Map.of("currentVersion", current));
        }
    }

    private boolean hasCoordinates(PlanPlace place) {
        BigDecimal lat = place.latitude();
        BigDecimal lng = place.longitude();
        return lat != null && lng != null && lat.abs().compareTo(BigDecimal.valueOf(90)) <= 0
                && lng.abs().compareTo(BigDecimal.valueOf(180)) <= 0 && (lat.signum() != 0 || lng.signum() != 0);
    }

    private record RouteKey(Long tripId, int dayNumber, long version) {
    }
}
