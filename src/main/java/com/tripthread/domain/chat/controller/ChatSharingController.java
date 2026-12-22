package com.tripthread.domain.chat.controller;

import com.tripthread.domain.chat.dto.request.ShareMessageRequest;
import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.dto.response.SharedPlaceItem;
import com.tripthread.domain.chat.service.ChatSharingService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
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
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/trips/{tripId}")
@Tag(name = "채팅")
public class ChatSharingController {
    private final ChatSharingService service;

    @PostMapping("/messages/share")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "공유 메시지 생성")
    @Operation(summary = "장소·게시물 공유", description = "공유 당시 장소 참조를 저장하고 커밋 후 공유 메시지를 발행합니다.")
    public ResponseEntity<ApiResponse<ChatMessage>> share(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long tripId,
            @Valid @RequestBody ShareMessageRequest request, BindingResult validation
    ) {
        // Keep the sharing-specific error contract without changing global validation handling.
        if (validation.hasErrors()) {
            throw new BusinessException(ErrorCode.CHAT_SHARE_TARGET_INVALID);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(service.share(tripId, principal.userId(), request)));
    }

    @GetMapping("/shared-places")
    @Operation(summary = "공유 장소 모아보기", description = "참여 전 참조를 포함한 방 전체 공유 장소를 중복 제거해 조회합니다.")
    public ApiResponse<PageResponse<SharedPlaceItem>> getSharedPlaces(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long tripId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(service.getSharedPlaces(tripId, principal.userId(), page, size));
    }
}
