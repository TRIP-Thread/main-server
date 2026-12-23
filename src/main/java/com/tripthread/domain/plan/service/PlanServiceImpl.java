package com.tripthread.domain.plan.service;

import com.tripthread.domain.ai.dto.AiItinerarySnapshot;
import com.tripthread.domain.ai.dto.AiItinerarySnapshot.Placement;
import com.tripthread.domain.ai.service.AiItineraryService;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.plan.domain.PlanPlacement;
import com.tripthread.domain.plan.dto.DayPlaces;
import com.tripthread.domain.plan.dto.request.AddPlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.ApplyAiItineraryRequest;
import com.tripthread.domain.plan.dto.request.MovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.RemovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.ReorderPlanDayRequest;
import com.tripthread.domain.plan.dto.response.AddPlanPlaceResponse;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanPlaceChangeResponse;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.dto.response.ReorderPlanDayResponse;
import com.tripthread.domain.plan.mapper.PlanScheduleMapper;
import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDate;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.RandomAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PlanServiceImpl implements PlanService {

    private final TripService tripService;
    private final PlanScheduleMapper planScheduleMapper;
    private final AiItineraryService aiItineraryService;
    private final PlaceService placeService;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<DayPlaces> getPlanForPostCourse(Long tripId, Long userId, Long expectedVersion) {
        Trip trip = tripService.requireActiveMemberForUpdate(tripId, userId);
        if (!Objects.equals(trip.getPlanningVersion(), expectedVersion)) {
            throw new BusinessException(ErrorCode.PLAN_VERSION_CONFLICT,
                    Map.of("currentVersion", trip.getPlanningVersion()));
        }
        Map<Integer, List<Long>> days = new LinkedHashMap<>();
        for (PlanPlacement place : planScheduleMapper.selectDayPlacements(tripId)) {
            if (place.dayNumber() > 0 && place.dayNumber() <= trip.getTotalDays()) {
                days.computeIfAbsent(place.dayNumber(), ignored -> new ArrayList<>()).add(place.placeId());
            }
        }
        return days.entrySet().stream()
                .map(day -> new DayPlaces(day.getKey(), List.copyOf(day.getValue())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PlanResponse getPlan(Long tripId, Long userId) {
        Trip trip = tripService.requireActiveMember(tripId, userId);
        List<PlanPlace> candidates = new ArrayList<>();
        Map<Integer, List<PlanPlace>> placesByDay = new HashMap<>();
        for (PlanPlace place : planScheduleMapper.selectPlaces(tripId)) {
            if (place.dayNumber() == null) {
                candidates.add(place);
            } else {
                placesByDay.computeIfAbsent(place.dayNumber(), day -> new ArrayList<>()).add(place);
            }
        }

        int totalDays = Math.toIntExact(trip.getTotalDays());
        LocalDate startDate = trip.getStartDate();
        return new PlanResponse(
                tripId, startDate, trip.getEndDate(), totalDays, trip.getPlanningVersion(), candidates,
                new PlanDays(startDate, totalDays, placesByDay)
        );
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AddPlanPlaceResponse addPlace(Long tripId, Long userId, AddPlanPlaceRequest request) {
        Trip trip = tripService.requireActiveMemberForUpdate(tripId, userId);
        long planningVersion = tripService.incrementPlanningVersion(trip, request.expectedVersion());
        Long requestedDay = request.dayNumber();
        if (requestedDay != null && (requestedDay < 1 || requestedDay > trip.getTotalDays())) {
            throw new BusinessException(ErrorCode.PLAN_INVALID_DAY_NUMBER);
        }
        if (!planScheduleMapper.existsPlace(request.placeId())) {
            throw new BusinessException(ErrorCode.PLACE_NOT_FOUND);
        }

        Integer dayNumber = requestedDay == null ? null : requestedDay.intValue();
        Integer visitOrder = dayNumber == null ? null : planScheduleMapper.nextVisitOrder(tripId, dayNumber);
        try {
            planScheduleMapper.insertPlace(tripId, request.placeId(), dayNumber, visitOrder, userId);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(ErrorCode.PLAN_PLACE_ALREADY_EXISTS);
        }

        AddPlanPlaceResponse.Status status = dayNumber == null
                ? AddPlanPlaceResponse.Status.CANDIDATE
                : AddPlanPlaceResponse.Status.DAY;
        return new AddPlanPlaceResponse(request.placeId(), status, dayNumber, visitOrder, planningVersion);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PlanPlaceChangeResponse movePlace(
            Long tripId, Long userId, Long placeId, MovePlanPlaceRequest request
    ) {
        Trip trip = tripService.requireActiveMemberForUpdate(tripId, userId);
        long planningVersion = tripService.incrementPlanningVersion(trip, request.expectedVersion());
        Integer dayNumber = validateDay(trip, request.dayNumber());
        PlanPlacement placement = requirePlacement(tripId, placeId);
        if (Objects.equals(placement.dayNumber(), dayNumber)) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }

        Integer visitOrder = dayNumber == null ? null : planScheduleMapper.nextVisitOrder(tripId, dayNumber);
        planScheduleMapper.updatePlacement(tripId, placeId, dayNumber, visitOrder);
        compactOriginalDay(tripId, placement);
        return new PlanPlaceChangeResponse(
                placeId, dayNumber == null ? PlanPlaceChangeResponse.Status.CANDIDATE : PlanPlaceChangeResponse.Status.DAY,
                dayNumber, visitOrder, planningVersion
        );
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PlanPlaceChangeResponse removePlace(
            Long tripId, Long userId, Long placeId, RemovePlanPlaceRequest request
    ) {
        Trip trip = tripService.requireActiveMemberForUpdate(tripId, userId);
        long planningVersion = tripService.incrementPlanningVersion(trip, request.expectedVersion());
        PlanPlacement placement = requirePlacement(tripId, placeId);
        PlanPlaceChangeResponse.Status status;
        if (placement.dayNumber() == null) {
            planScheduleMapper.deletePlacement(tripId, placeId);
            status = PlanPlaceChangeResponse.Status.UNREGISTERED;
        } else {
            planScheduleMapper.updatePlacement(tripId, placeId, null, null);
            compactOriginalDay(tripId, placement);
            status = PlanPlaceChangeResponse.Status.CANDIDATE;
        }
        return new PlanPlaceChangeResponse(placeId, status, null, null, planningVersion);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReorderPlanDayResponse reorderDay(
            Long tripId, Long userId, Long dayNumber, ReorderPlanDayRequest request
    ) {
        Trip trip = tripService.requireActiveMemberForUpdate(tripId, userId);
        long planningVersion = tripService.incrementPlanningVersion(trip, request.expectedVersion());
        int targetDay = validateDay(trip, dayNumber);
        List<Long> currentIds = planScheduleMapper.selectDayPlaceIds(tripId, targetDay);
        List<Long> requestedIds = request.placeIds();
        if (requestedIds.size() != currentIds.size()
                || !new HashSet<>(requestedIds).equals(new HashSet<>(currentIds))) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }
        if (!requestedIds.isEmpty()) {
            planScheduleMapper.updateVisitOrders(tripId, targetDay, requestedIds);
        }
        return new ReorderPlanDayResponse(targetDay, requestedIds, planningVersion);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PlanResponse applyAiItinerary(Long tripId, Long userId, ApplyAiItineraryRequest request) {
        Trip trip = tripService.requireActiveMemberForUpdate(tripId, userId);
        tripService.incrementPlanningVersion(trip, request.expectedVersion());
        AiItinerarySnapshot snapshot = aiItineraryService.getItinerarySnapshot(tripId, request.aiItineraryId());
        List<PlanPlacement> placements = appliedPlacements(snapshot, trip.getTotalDays());
        List<Long> placeIds = placements.stream().map(PlanPlacement::placeId).toList();
        if (!placeIds.isEmpty() && !placeService.getPlaceSummaries(placeIds).keySet().containsAll(placeIds)) {
            throw new BusinessException(ErrorCode.PLACE_NOT_FOUND);
        }

        // Preserve registration identity and provenance; only replace the room's DAY arrangement.
        planScheduleMapper.moveAllDayPlacesToCandidates(tripId);
        if (!placements.isEmpty()) {
            planScheduleMapper.upsertPlacements(tripId, userId, placements);
        }
        return getPlan(tripId, userId);
    }

    private List<PlanPlacement> appliedPlacements(AiItinerarySnapshot snapshot, long totalDays) {
        List<PlanPlacement> placements = new ArrayList<>();
        Map<Integer, Integer> orders = new HashMap<>();
        var seen = new HashSet<Long>();
        for (Placement place : snapshot.places().stream()
                .sorted(Comparator.comparingInt(Placement::dayNumber).thenComparingInt(Placement::visitOrder)).toList()) {
            if (place.placeId() == null || place.dayNumber() < 1 || place.dayNumber() > snapshot.totalDays()
                    || place.visitOrder() < 1 || !seen.add(place.placeId())) {
                throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
            }
            Integer day = place.dayNumber() > totalDays ? null : place.dayNumber();
            Integer order = day == null ? null : orders.merge(day, 1, Integer::sum);
            placements.add(new PlanPlacement(place.placeId(), day, order));
        }
        return placements;
    }

    private Integer validateDay(Trip trip, Long dayNumber) {
        if (dayNumber != null && (dayNumber < 1 || dayNumber > trip.getTotalDays())) {
            throw new BusinessException(ErrorCode.PLAN_INVALID_DAY_NUMBER);
        }
        return dayNumber == null ? null : Math.toIntExact(dayNumber);
    }

    private PlanPlacement requirePlacement(Long tripId, Long placeId) {
        PlanPlacement placement = planScheduleMapper.selectPlacement(tripId, placeId);
        if (placement == null) {
            throw new BusinessException(ErrorCode.PLAN_PLACE_NOT_FOUND);
        }
        return placement;
    }

    private void compactOriginalDay(Long tripId, PlanPlacement placement) {
        if (placement.dayNumber() != null) {
            planScheduleMapper.compactVisitOrders(tripId, placement.dayNumber(), placement.visitOrder());
        }
    }

    // Only registered places are retained. Jackson can read each day as it writes the JSON array.
    private static final class PlanDays extends AbstractList<PlanResponse.Day> implements RandomAccess {

        private final LocalDate startDate;
        private final int totalDays;
        private final Map<Integer, List<PlanPlace>> placesByDay;

        private PlanDays(LocalDate startDate, int totalDays, Map<Integer, List<PlanPlace>> placesByDay) {
            this.startDate = startDate;
            this.totalDays = totalDays;
            this.placesByDay = placesByDay;
        }

        @Override
        public PlanResponse.Day get(int index) {
            Objects.checkIndex(index, totalDays);
            int dayNumber = index + 1;
            return new PlanResponse.Day(dayNumber, startDate.plusDays(index), placesByDay.getOrDefault(dayNumber, List.of()));
        }

        @Override
        public int size() {
            return totalDays;
        }
    }
}
