package com.tripthread.domain.chat.websocket;

import com.tripthread.domain.trip.dto.response.TripChatMembership;
import com.tripthread.domain.trip.service.TripChatService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.AuthPrincipal;
import com.tripthread.global.security.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ChatInboundInterceptor implements ChannelInterceptor {
    private final JwtTokenProvider tokens;
    private final TripChatService memberships;
    private final ChatSessionRegistry sessions;
    private final ChatConnectionValidator validator;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor headers = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (headers == null || headers.getCommand() == null) {
            return message;
        }
        String sessionId = headers.getSessionId();
        StompCommand command = headers.getCommand();
        if (command == StompCommand.CONNECT) {
            connect(headers);
        } else if (command == StompCommand.SEND || command == StompCommand.SUBSCRIBE) {
            ChatConnection connection = validator.requireValid(sessionId);
            String expected = command == StompCommand.SEND
                    ? "/app/trips/" + connection.tripId() + "/messages"
                    : "/topic/trips/" + connection.tripId() + "/messages";
            if (!expected.equals(headers.getDestination())
                    && !(command == StompCommand.SUBSCRIBE && "/user/queue/errors".equals(headers.getDestination()))) {
                throw new BusinessException(ErrorCode.TRIP_FORBIDDEN);
            }
        } else if (command != StompCommand.DISCONNECT && command != StompCommand.UNSUBSCRIBE) {
            throw new BusinessException(ErrorCode.COMMON_FORBIDDEN);
        }
        return message;
    }

    private void connect(StompHeaderAccessor headers) {
        if (sessions.find(headers.getSessionId()) != null) {
            throw new BusinessException(ErrorCode.COMMON_BAD_REQUEST);
        }
        String authorization = headers.getFirstNativeHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
        }
        String token = authorization.substring(7);
        AuthPrincipal principal = tokens.parseAccessToken(token);
        Long tripId;
        try {
            tripId = Long.valueOf(headers.getFirstNativeHeader("tripId"));
            if (tripId < 1) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            throw new BusinessException(ErrorCode.COMMON_BAD_REQUEST);
        }
        TripChatMembership member = memberships.getMembership(tripId, principal.userId());
        ChatConnection connection = new ChatConnection(tripId, principal.userId(), token, member);
        sessions.bind(headers.getSessionId(), connection);
        validator.requireValid(headers.getSessionId());
        headers.setUser(connection);
    }
}
