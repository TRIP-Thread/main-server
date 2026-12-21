package com.tripthread.domain.user.controller;

import com.tripthread.domain.user.dto.request.UserSearchRequest;
import com.tripthread.domain.user.dto.response.MyProfileResponse;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse;
import com.tripthread.domain.user.dto.response.UserProfileResponse;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.domain.user.service.UserQueryService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.response.PageResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users")
@Tag(name = "사용자")
public class UserController {

    private final UserQueryService userQueryService;

    @GetMapping("/me")
    @Operation(summary = "내 프로필 조회", description = "내 게시물 수와 저장한 장소 수를 포함합니다.")
    public ApiResponse<MyProfileResponse> getMyProfile(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(userQueryService.getMyProfile(principal.userId()));
    }

    @GetMapping("/search")
    @Operation(
            summary = "사용자 닉네임 검색",
            description = "닉네임 일부가 일치하는 활성 회원을 검색합니다. 기본값은 excludeMe=true, page=0, size=20이며 최대 50명입니다."
    )
    public ApiResponse<PageResponse<UserSummary>> searchUsers(
            @AuthenticationPrincipal AuthPrincipal principal,
            @ParameterObject @Valid @ModelAttribute UserSearchRequest search,
            @RequestParam(name = "excludeMe", defaultValue = "true") boolean excludeMe,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return ApiResponse.ok(userQueryService.findUsers(principal.userId(), search.nickname(), excludeMe, page, size));
    }

    @GetMapping("/{userId}")
    @Operation(summary = "작성자 프로필 조회", description = "활성 회원의 공개 프로필과 게시물 수를 조회합니다.")
    public ApiResponse<UserProfileResponse> getProfile(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable long userId
    ) {
        return ApiResponse.ok(userQueryService.getProfile(principal.userId(), userId));
    }

    @GetMapping("/{userId}/posts")
    @Operation(
            summary = "작성자 게시물 목록 조회",
            description = "삭제되지 않은 게시물을 최신순으로 조회합니다. 기본값은 page=0, size=20이며 최대 50건입니다."
    )
    public ApiResponse<PageResponse<UserPostSummaryResponse>> getPosts(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable long userId,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return ApiResponse.ok(userQueryService.findPosts(principal.userId(), userId, page, size));
    }
}
