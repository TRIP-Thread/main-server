package com.tripthread.domain.place.controller;

import com.tripthread.domain.place.dto.response.PlaceDetailResponse;
import com.tripthread.domain.place.dto.response.PlaceListItem;
import com.tripthread.domain.place.dto.response.PlacePostResponse;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.response.PageResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/places")
@Tag(name = "장소")
public class PlaceController {

    private final PlaceService placeService;

    @GetMapping
    @Operation(
            summary = "장소 목록 조회",
            description = "장소명·지역·주소를 부분 검색합니다. category는 ATTRACTION, CAFE, RESTAURANT 중 하나이며 "
                    + "생략 시 전체입니다. region은 정확히 일치하는 지역을 필터링합니다. size는 1~50입니다."
    )
    public ApiResponse<PageResponse<PlaceListItem>> findPlaces(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String region,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(placeService.findPlaces(principal.userId(), keyword, category, region, page, size));
    }

    @GetMapping("/{placeId}")
    @Operation(summary = "장소 상세 조회", description = "좌표와 개인 저장 여부를 조회합니다. 저장된 AI 요약이 없으면 aiSummary는 null입니다.")
    public ApiResponse<PlaceDetailResponse> getPlace(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable long placeId
    ) {
        return ApiResponse.ok(placeService.getPlace(principal.userId(), placeId));
    }

    @GetMapping("/{placeId}/posts")
    @Operation(summary = "장소 관련 피드 조회", description = "장소가 연결된 게시물을 중복 없이 최신순으로 조회합니다. size는 1~50입니다.")
    public ApiResponse<PageResponse<PlacePostResponse>> findPosts(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable long placeId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(placeService.findPosts(principal.userId(), placeId, page, size));
    }
}
