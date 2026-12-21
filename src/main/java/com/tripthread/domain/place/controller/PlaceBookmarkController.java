package com.tripthread.domain.place.controller;

import com.tripthread.domain.place.dto.response.BookmarkedPlaceItem;
import com.tripthread.domain.place.dto.response.PlaceBookmarkResponse;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.response.PageResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
@Tag(name = "장소")
public class PlaceBookmarkController {

    private final PlaceService placeService;

    @PostMapping("/places/{placeId}/bookmark")
    @Operation(summary = "개인 장소 저장", description = "이미 저장한 장소는 최초 저장 시각을 유지합니다.")
    public ApiResponse<PlaceBookmarkResponse> createBookmark(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable long placeId
    ) {
        return ApiResponse.ok(placeService.createBookmark(principal.userId(), placeId));
    }

    @DeleteMapping("/places/{placeId}/bookmark")
    @Operation(summary = "개인 장소 저장 해제", description = "저장하지 않은 장소도 해제에 성공합니다.")
    public ApiResponse<PlaceBookmarkResponse> deleteBookmark(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable long placeId
    ) {
        return ApiResponse.ok(placeService.deleteBookmark(principal.userId(), placeId));
    }

    @GetMapping("/users/me/bookmarked-places")
    @Operation(summary = "내 저장 장소 목록 조회", description = "공동 일정과 무관하게 최근 저장순으로 조회합니다. size는 1~50입니다.")
    public ApiResponse<PageResponse<BookmarkedPlaceItem>> findBookmarkedPlaces(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(placeService.findBookmarkedPlaces(principal.userId(), page, size));
    }
}
