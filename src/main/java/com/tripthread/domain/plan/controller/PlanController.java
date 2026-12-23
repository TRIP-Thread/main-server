package com.tripthread.domain.plan.controller;

import com.tripthread.domain.plan.dto.request.AddPlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.ApplyAiItineraryRequest;
import com.tripthread.domain.plan.dto.request.MovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.RemovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.ReorderPlanDayRequest;
import com.tripthread.domain.plan.dto.response.AddPlanPlaceResponse;
import com.tripthread.domain.plan.dto.response.PlanPlaceChangeResponse;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.dto.response.ReorderPlanDayResponse;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/trips/{tripId}/plan")
@Tag(name = "공동 일정")
public class PlanController {

    private final PlanService planService;

    @GetMapping
    @Operation(summary = "공동 일정 조회", description = "활성 멤버에게 여행 기간, 후보지, DAY별 장소와 일정 버전을 반환합니다.")
    public ApiResponse<PlanResponse> getPlan(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId
    ) {
        return ApiResponse.ok(planService.getPlan(tripId, principal.userId()));
    }

    @PostMapping("/apply-ai")
    @Operation(summary = "AI 추천 일정 적용", description = "승인한 추천안으로 DAY 배치를 교체하고 초과 DAY 장소는 후보지에 배치합니다.")
    public ApiResponse<PlanResponse> applyAiItinerary(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @Valid @RequestBody ApplyAiItineraryRequest request
    ) {
        return ApiResponse.ok(planService.applyAiItinerary(tripId, principal.userId(), request));
    }

    @PatchMapping("/places/{placeId}")
    @Operation(summary = "공동 일정 장소 이동", description = "후보지 또는 DAY로 이동하고 원래 DAY의 방문 순서를 정리합니다.")
    public ApiResponse<PlanPlaceChangeResponse> movePlace(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @PathVariable Long placeId,
            @Valid @RequestBody MovePlanPlaceRequest request
    ) {
        return ApiResponse.ok(planService.movePlace(tripId, principal.userId(), placeId, request));
    }

    @PostMapping("/places/{placeId}/remove")
    @Operation(summary = "공동 일정 장소 제거", description = "DAY 장소는 후보지로 복귀시키고 후보지는 일정에서 등록 해제합니다.")
    public ApiResponse<PlanPlaceChangeResponse> removePlace(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @PathVariable Long placeId,
            @Valid @RequestBody RemovePlanPlaceRequest request
    ) {
        return ApiResponse.ok(planService.removePlace(tripId, principal.userId(), placeId, request));
    }

    @PatchMapping("/days/{dayNumber}/order")
    @Operation(summary = "DAY 방문 순서 변경", description = "해당 DAY의 전체 장소를 요청 배열 순서대로 배치합니다.")
    public ApiResponse<ReorderPlanDayResponse> reorderDay(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @PathVariable Long dayNumber,
            @Valid @RequestBody ReorderPlanDayRequest request
    ) {
        return ApiResponse.ok(planService.reorderDay(tripId, principal.userId(), dayNumber, request));
    }

    @PostMapping("/places")
    @Operation(summary = "공동 일정 장소 추가", description = "미등록 장소를 후보지 또는 지정 DAY의 마지막에 추가합니다.")
    public ResponseEntity<ApiResponse<AddPlanPlaceResponse>> addPlace(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @Valid @RequestBody AddPlanPlaceRequest request
    ) {
        AddPlanPlaceResponse response = planService.addPlace(tripId, principal.userId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(response));
    }
}
