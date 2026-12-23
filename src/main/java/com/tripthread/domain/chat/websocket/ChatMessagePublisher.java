package com.tripthread.domain.chat.websocket;

import com.tripthread.domain.chat.event.ChatMessageCommitted;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
@Slf4j
public class ChatMessagePublisher {
    private final SimpMessagingTemplate messaging;
    private final ObjectMapper json;

    @TransactionalEventListener
    public void onMessageCommitted(ChatMessageCommitted event) {
        var message = event.message();
        var headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setHeader(ChatOutboundInterceptor.MESSAGE_ID, message.messageId());
        headers.setLeaveMutable(true);
        try {
            messaging.convertAndSend("/topic/trips/" + message.tripId() + "/messages",
                    json.writeValueAsBytes(message), headers.getMessageHeaders());
        } catch (RuntimeException ex) {
            // Persistence has committed. Reconnect/history retrieval can recover a delivery failure.
            log.error("Chat delivery failed for message {}", message.messageId());
        }
    }
}
