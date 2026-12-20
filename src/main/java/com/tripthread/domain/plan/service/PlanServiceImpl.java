package com.tripthread.domain.plan.service;

import com.tripthread.domain.plan.dto.request.AddPlanPlaceRequest;
import com.tripthread.domain.plan.dto.response.AddPlanPlaceResponse;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.mapper.PlanScheduleMapper;
import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PlanServiceImpl implements PlanService {

    private final TripService tripService;
    private final PlanScheduleMapper planScheduleMapper;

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
        List<PlanResponse.Day> days = IntStream.rangeClosed(1, totalDays)
                .mapToObj(day -> new PlanResponse.Day(
                        day, trip.getStartDate().plusDays(day - 1L), placesByDay.getOrDefault(day, List.of())
                ))
                .toList();
        return new PlanResponse(
                tripId, trip.getStartDate(), trip.getEndDate(), totalDays, trip.getPlanningVersion(), candidates, days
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
}
