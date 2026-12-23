package com.tripthread.domain.plan.controller;

import com.tripthread.domain.plan.dto.response.DayRouteResponse;
import com.tripthread.domain.plan.service.DayRouteService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@Tag(name = "공동 일정")
public class DayRouteController {

    private final DayRouteService dayRouteService;

    @GetMapping("/api/v1/trips/{tripId}/plan/days/{dayNumber}/route")
    @Operation(summary = "공동 일정 DAY별 자동차 경로와 예상 이동 시간 조회")
    public ApiResponse<DayRouteResponse> getDayRoute(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @PathVariable int dayNumber,
            @RequestParam long expectedVersion
    ) {
        return ApiResponse.ok(dayRouteService.getDayRoute(tripId, principal.userId(), dayNumber, expectedVersion));
    }
}
