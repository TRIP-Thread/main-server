package com.tripthread.domain.feed.controller;

import com.tripthread.domain.feed.dto.request.CreatePostRequest;
import com.tripthread.domain.feed.dto.request.UpdatePostRequest;
import com.tripthread.domain.feed.dto.response.PostDetailResponse;
import com.tripthread.domain.feed.dto.response.PostLikeResponse;
import com.tripthread.domain.feed.service.FeedCommandService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/posts")
@Tag(name = "피드")
public class FeedCommandController {

    private final FeedCommandService commands;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "게시물 작성", description = """
            request(application/json)와 images(장당 5MB 이하 jpg, jpeg, png, webp 파일 1~5장)를 전송합니다.
            본문은 최대 1,000자입니다. SINGLE은 공통 장소 ID 하나 또는 이미지 수만큼 같은 ID를,
            MULTI는 이미지 순서에 맞춰 장소 ID를 지정합니다.""")
    public ApiResponse<PostDetailResponse> createPost(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestPart("request") CreatePostRequest request,
            @RequestPart(value = "images", required = false) List<MultipartFile> images
    ) {
        return ApiResponse.ok(commands.createPost(principal.userId(), request, images));
    }

    @PatchMapping("/{postId}")
    @Operation(summary = "게시물 본문 수정", description = "작성자만 본문을 수정할 수 있습니다. 이미지와 장소는 유지됩니다.")
    public ApiResponse<PostDetailResponse> updatePost(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable long postId,
            @Valid @RequestBody UpdatePostRequest request
    ) {
        return ApiResponse.ok(commands.updatePost(principal.userId(), postId, request.content()));
    }

    @DeleteMapping("/{postId}")
    @Operation(summary = "게시물 논리 삭제", description = "공유 메시지와 장소 참조, 이미지 파일은 보존됩니다.")
    public ApiResponse<Void> deletePost(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable long postId) {
        commands.deletePost(principal.userId(), postId);
        return ApiResponse.ok();
    }

    @PostMapping("/{postId}/like")
    @Operation(summary = "게시물 좋아요 등록", description = "중복 요청 시에도 좋아요는 한 번만 집계됩니다.")
    public ApiResponse<PostLikeResponse> likePost(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable long postId) {
        return ApiResponse.ok(commands.likePost(principal.userId(), postId));
    }

    @DeleteMapping("/{postId}/like")
    @Operation(summary = "게시물 좋아요 취소", description = "이미 취소한 경우에도 현재 좋아요 수를 반환합니다.")
    public ApiResponse<PostLikeResponse> unlikePost(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable long postId) {
        return ApiResponse.ok(commands.unlikePost(principal.userId(), postId));
    }
}
