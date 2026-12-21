package com.tripthread.domain.chat.controller;

import com.tripthread.domain.chat.dto.request.SendTextMessageRequest;
import com.tripthread.domain.chat.service.ChatService;
import com.tripthread.domain.chat.websocket.ChatConnectionValidator;
import com.tripthread.domain.chat.websocket.ChatSessionRegistry;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.error.ErrorResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;
import tools.jackson.databind.ObjectMapper;

@Controller
@RequiredArgsConstructor
public class ChatStompController {
    private final ChatService service;
    private final ChatConnectionValidator validator;
    private final ChatSessionRegistry sessions;
    private final ObjectMapper json;

    @MessageMapping("/trips/{tripId}/messages")
    public void send(byte[] payload, @Header("simpSessionId") String sessionId) {
        var connection = validator.requireValid(sessionId);
        SendTextMessageRequest request;
        try {
            request = json.readValue(payload, SendTextMessageRequest.class);
        } catch (RuntimeException ex) {
            throw new BusinessException(ErrorCode.COMMON_BAD_REQUEST);
        }
        if (request == null) {
            throw new BusinessException(ErrorCode.COMMON_BAD_REQUEST);
        }
        service.sendText(connection.tripId(), connection.userId(), connection.membership(), request.content());
    }

    @MessageExceptionHandler(Exception.class)
    @SendToUser(value = "/queue/errors", broadcast = false)
    public ErrorResponse handleError(Exception error, @Header("simpSessionId") String sessionId) {
        ErrorCode code = error instanceof BusinessException business
                ? business.getErrorCode() : ErrorCode.COMMON_INTERNAL_ERROR;
        if (code.getStatus().is4xxClientError()
                && code != ErrorCode.CHAT_MESSAGE_EMPTY && code != ErrorCode.CHAT_MESSAGE_TOO_LONG
                && code != ErrorCode.COMMON_BAD_REQUEST && code != ErrorCode.COMMON_INVALID_INPUT) {
            sessions.reject(sessionId, code);
            return null;
        }
        return ErrorResponse.of(code);
    }
}
