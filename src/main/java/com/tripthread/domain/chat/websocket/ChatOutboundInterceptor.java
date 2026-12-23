package com.tripthread.domain.chat.websocket;

import com.tripthread.global.error.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ExecutorChannelInterceptor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ChatOutboundInterceptor implements ExecutorChannelInterceptor {
    public static final String MESSAGE_ID = "chatMessageId";
    private final ChatConnectionValidator validator;
    private final ChatSessionRegistry sessions;

    @Override
    public Message<?> beforeHandle(Message<?> message, MessageChannel channel, MessageHandler handler) {
        if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) != SimpMessageType.MESSAGE) {
            return message;
        }
        String sessionId = SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
        try {
            ChatConnection connection = validator.requireValid(sessionId);
            String destination = SimpMessageHeaderAccessor.getDestination(message.getHeaders());
            if (destination != null && destination.startsWith("/topic/")) {
                Object id = message.getHeaders().get(MESSAGE_ID);
                if (!("/topic/trips/" + connection.tripId() + "/messages").equals(destination)
                        || !(id instanceof Number number)
                        || !connection.membership().canReceive(number.longValue())) {
                    return null;
                }
            }
            return message;
        } catch (BusinessException ex) {
            sessions.reject(sessionId, ex.getErrorCode());
            return null;
        }
    }
}
