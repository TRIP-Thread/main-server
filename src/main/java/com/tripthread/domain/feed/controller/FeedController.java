package com.tripthread.domain.feed.controller;

import com.tripthread.domain.feed.dto.response.PostDetailResponse;
import com.tripthread.domain.feed.dto.response.PostSummaryResponse;
import com.tripthread.domain.feed.service.FeedService;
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
@RequestMapping("/api/v1/posts")
@Tag(name = "피드")
public class FeedController {

    private final FeedService feedService;

    @GetMapping
    @Operation(
            summary = "홈 피드 목록 조회",
            description = "회원 게시물과 AI 생성 게시물을 최신순으로 조회합니다. page는 0 이상, size는 1~50입니다."
    )
    public ApiResponse<PageResponse<PostSummaryResponse>> findPosts(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(feedService.findPosts(principal.userId(), page, size));
    }

    @GetMapping("/{postId}")
    @Operation(summary = "게시물 상세 조회", description = "이미지별 장소 정보를 포함합니다. 삭제되었거나 없는 게시물은 404를 반환합니다.")
    public ApiResponse<PostDetailResponse> getPost(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable long postId
    ) {
        return ApiResponse.ok(feedService.getPost(principal.userId(), postId));
    }
}
