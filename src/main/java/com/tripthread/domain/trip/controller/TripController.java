package com.tripthread.domain.trip.controller;

import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.request.UpdateTripPeriodRequest;
import com.tripthread.domain.trip.dto.response.CreateTripResponse;
import com.tripthread.domain.trip.dto.response.TripDetailResponse;
import com.tripthread.domain.trip.dto.response.TripListItem;
import com.tripthread.domain.trip.dto.response.UpdateTripPeriodResponse;
import com.tripthread.domain.trip.service.TripDetailService;
import com.tripthread.domain.trip.service.TripListService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.response.PageResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/trips")
@Tag(name = "여행방")
public class TripController {

    private final TripService tripService;
    private final TripDetailService tripDetailService;
    private final TripListService tripListService;

    @GetMapping
    @Operation(
            summary = "여행방 목록 조회",
            description = "내 여행방을 조회합니다. page는 0 이상, size는 1~50입니다. placeId를 보내면 방별 장소 등록 상태를 반환합니다."
    )
    public ApiResponse<PageResponse<TripListItem>> getTripList(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "placeId", required = false) Long placeId
    ) {
        return ApiResponse.ok(tripListService.findTrips(principal.userId(), page, size, placeId));
    }

    @PostMapping
    @Operation(summary = "여행방 생성", description = "여행명과 기간을 받아 여행방을 만들고 요청자를 첫 멤버로 등록합니다.")
    public ResponseEntity<ApiResponse<CreateTripResponse>> createTrip(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody CreateTripRequest request
    ) {
        CreateTripResponse response = tripService.createTrip(principal.userId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(response));
    }

    @GetMapping("/{tripId}")
    @Operation(summary = "여행방 상세 조회", description = "활성 멤버에게 여행방 정보, 참여 멤버와 대기 초대를 반환합니다.")
    public ApiResponse<TripDetailResponse> getTripDetail(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId
    ) {
        return ApiResponse.ok(tripDetailService.getTripDetail(tripId, principal.userId()));
    }

    @PatchMapping("/{tripId}/period")
    @Operation(
            summary = "여행 기간 변경",
            description = "일정 버전을 확인하고 여행 기간을 변경합니다. 기간을 벗어난 DAY의 장소는 후보지로 옮깁니다."
    )
    public ApiResponse<UpdateTripPeriodResponse> updateTripPeriod(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @Valid @RequestBody UpdateTripPeriodRequest request
    ) {
        return ApiResponse.ok(tripService.updateTripPeriod(tripId, principal.userId(), request));
    }

    @DeleteMapping("/{tripId}/members/me")
    @Operation(summary = "여행방 나가기", description = "내 멤버십을 종료하고 마지막 멤버가 나가면 여행방을 논리 삭제합니다.")
    public ApiResponse<Void> leaveTrip(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId
    ) {
        tripService.leaveTrip(tripId, principal.userId());
        return ApiResponse.ok();
    }
}
