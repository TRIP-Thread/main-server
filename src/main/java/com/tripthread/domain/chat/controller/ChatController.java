package com.tripthread.domain.chat.controller;

import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.dto.response.ReadMessagesResponse;
import com.tripthread.domain.chat.service.ChatService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.response.CursorResponse;
import com.tripthread.global.security.AuthPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/trips/{tripId}/messages")
public class ChatController {
    private final ChatService service;

    @GetMapping
    public ApiResponse<CursorResponse<ChatMessage>> getMessages(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long tripId,
            @RequestParam(required = false) Long beforeMessageId, @RequestParam(defaultValue = "30") int size
    ) {
        return ApiResponse.ok(service.getMessages(tripId, principal.userId(), beforeMessageId, size));
    }

    @PostMapping("/read")
    public ApiResponse<ReadMessagesResponse> markRead(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long tripId
    ) {
        return ApiResponse.ok(service.markRead(tripId, principal.userId()));
    }
}
