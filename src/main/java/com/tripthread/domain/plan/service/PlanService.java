package com.tripthread.domain.plan.service;

import com.tripthread.domain.plan.dto.DayPlaces;
import com.tripthread.domain.plan.dto.request.AddPlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.ApplyAiItineraryRequest;
import com.tripthread.domain.plan.dto.request.MovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.RemovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.ReorderPlanDayRequest;
import com.tripthread.domain.plan.dto.response.AddPlanPlaceResponse;
import com.tripthread.domain.plan.dto.response.PlanPlaceChangeResponse;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.dto.response.ReorderPlanDayResponse;
import java.util.List;

public interface PlanService {

    PlanResponse getPlan(Long tripId, Long userId);

    /** 게시물 저장 트랜잭션에서 버전을 변경하지 않고 DAY별 방문 순서를 읽는다. */
    List<DayPlaces> getPlanForPostCourse(Long tripId, Long userId, Long expectedVersion);

    PlanResponse applyAiItinerary(Long tripId, Long userId, ApplyAiItineraryRequest request);

    PlanPlaceChangeResponse movePlace(Long tripId, Long userId, Long placeId, MovePlanPlaceRequest request);

    PlanPlaceChangeResponse removePlace(Long tripId, Long userId, Long placeId, RemovePlanPlaceRequest request);

    ReorderPlanDayResponse reorderDay(Long tripId, Long userId, Long dayNumber, ReorderPlanDayRequest request);

    AddPlanPlaceResponse addPlace(Long tripId, Long userId, AddPlanPlaceRequest request);
}
