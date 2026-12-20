package com.tripthread.domain.plan.controller;

import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
}
