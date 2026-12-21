package com.tripthread.domain.notice.controller;

import com.tripthread.domain.notice.dto.request.NoticeWriteRequest;
import com.tripthread.domain.notice.dto.response.NoticeDetailResponse;
import com.tripthread.domain.notice.dto.response.NoticeListItem;
import com.tripthread.domain.notice.service.NoticeService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.response.PageResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/notices")
@Tag(name = "공지사항")
public class NoticeController {

    private final NoticeService noticeService;

    @GetMapping
    @SecurityRequirements
    @Operation(summary = "공지사항 목록 조회", description = "최신순으로 조회합니다. page는 0 이상, size는 1~50입니다.")
    public ApiResponse<PageResponse<NoticeListItem>> findNotices(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(noticeService.findNotices(page, size));
    }

    @GetMapping("/{noticeId}")
    @SecurityRequirements
    @Operation(summary = "공지사항 상세 조회")
    public ApiResponse<NoticeDetailResponse> getNotice(@PathVariable long noticeId) {
        return ApiResponse.ok(noticeService.getNotice(noticeId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "공지사항 작성", description = "관리자 전용입니다. 제목(최대 200자)과 본문은 모두 필수입니다.")
    public ApiResponse<NoticeDetailResponse> createNotice(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody NoticeWriteRequest request
    ) {
        return ApiResponse.ok(noticeService.createNotice(principal.userId(), request));
    }

    @PatchMapping("/{noticeId}")
    @Operation(summary = "공지사항 수정", description = "관리자가 제목(최대 200자)과 본문을 함께 수정합니다.")
    public ApiResponse<NoticeDetailResponse> updateNotice(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable long noticeId,
            @Valid @RequestBody NoticeWriteRequest request
    ) {
        return ApiResponse.ok(noticeService.updateNotice(principal.userId(), noticeId, request));
    }

    @DeleteMapping("/{noticeId}")
    @Operation(summary = "공지사항 삭제", description = "관리자만 공지사항을 삭제할 수 있습니다.")
    public ApiResponse<Void> deleteNotice(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable long noticeId
    ) {
        noticeService.deleteNotice(principal.userId(), noticeId);
        return ApiResponse.ok();
    }
}
