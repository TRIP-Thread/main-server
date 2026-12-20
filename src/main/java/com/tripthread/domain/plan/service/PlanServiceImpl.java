package com.tripthread.domain.plan.service;

import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.mapper.PlanScheduleMapper;
import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.service.TripService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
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
}
