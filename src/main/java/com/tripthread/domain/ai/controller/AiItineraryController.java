package com.tripthread.domain.ai.controller;

import com.tripthread.domain.ai.dto.request.SaveAiItineraryRequest;
import com.tripthread.domain.ai.dto.response.AiItineraryDetailResponse;
import com.tripthread.domain.ai.dto.response.AiItineraryListResponse;
import com.tripthread.domain.ai.service.AiItineraryManagementService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/trips/{tripId}/ai-itineraries")
@Tag(name = "AI 추천 일정")
public class AiItineraryController {

    private final AiItineraryManagementService service;

    @PostMapping("/{aiItineraryId}/save")
    @Operation(summary = "AI 추천 일정 저장",
            description = "방별 최대 3개까지 저장합니다. 제목은 최대 100자이며 생략하거나 공백이면 기존 제목을 유지합니다.")
    public ApiResponse<AiItineraryDetailResponse> saveItinerary(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @PathVariable Long aiItineraryId,
            @Valid @RequestBody(required = false) SaveAiItineraryRequest request
    ) {
        return ApiResponse.ok(service.saveItinerary(tripId, principal.userId(), aiItineraryId, request));
    }

    @GetMapping
    @Operation(summary = "저장된 AI 일정 목록 조회", description = "해당 여행방의 저장본을 최근 저장순으로 반환합니다.")
    public ApiResponse<AiItineraryListResponse> getSavedItineraries(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId
    ) {
        return ApiResponse.ok(service.getSavedItineraries(tripId, principal.userId()));
    }

    @GetMapping("/{aiItineraryId}")
    @Operation(summary = "AI 추천 일정 상세 조회", description = "생성 직후 또는 저장된 일정과 현재 등록 장소 중 누락된 장소를 조회합니다.")
    public ApiResponse<AiItineraryDetailResponse> getItinerary(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @PathVariable Long aiItineraryId
    ) {
        return ApiResponse.ok(service.getItinerary(tripId, principal.userId(), aiItineraryId));
    }

    @DeleteMapping("/{aiItineraryId}")
    @Operation(summary = "저장된 AI 일정 삭제", description = "공동 일정은 유지하고 해당 여행방의 저장본만 삭제합니다.")
    public ApiResponse<Void> deleteItinerary(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @PathVariable Long aiItineraryId
    ) {
        service.deleteItinerary(tripId, principal.userId(), aiItineraryId);
        return ApiResponse.ok();
    }
}
