package com.tripthread.domain.chat.websocket;

import com.tripthread.domain.trip.event.TripMembershipEnded;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.error.ErrorResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompEncoder;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class ChatSessionRegistry {
    private final ObjectMapper json;
    private final Map<String, WebSocketSession> sockets = new ConcurrentHashMap<>();
    private final Map<String, ChatConnection> connections = new ConcurrentHashMap<>();

    public void register(WebSocketSession socket) {
        sockets.put(socket.getId(), socket);
    }

    public void bind(String sessionId, ChatConnection connection) {
        connections.put(sessionId, connection);
    }

    public ChatConnection find(String sessionId) {
        return connections.get(sessionId);
    }

    public void remove(String sessionId) {
        connections.remove(sessionId);
        sockets.remove(sessionId);
    }

    public void reject(String sessionId, ErrorCode code) {
        WebSocketSession socket = sockets.remove(sessionId);
        connections.remove(sessionId);
        if (socket == null) {
            return;
        }
        try {
            synchronized (socket) {
                if (socket.isOpen()) {
                    StompHeaderAccessor headers = StompHeaderAccessor.create(StompCommand.ERROR);
                    headers.setContentType(MediaType.APPLICATION_JSON);
                    byte[] body = json.writeValueAsString(ErrorResponse.of(code)).getBytes(StandardCharsets.UTF_8);
                    socket.sendMessage(new TextMessage(new StompEncoder().encode(headers.getMessageHeaders(), body)));
                }
            }
        } catch (IOException | IllegalStateException ignored) {
            // A concurrent transport write or peer disconnect must not prevent permission revocation.
        } finally {
            try {
                socket.close(CloseStatus.POLICY_VIOLATION);
            } catch (IOException | IllegalStateException ignored) {
                // The socket can already be closed; the registry was cleared first.
            }
        }
    }

    @TransactionalEventListener
    public void onMembershipEnded(TripMembershipEnded event) {
        connections.forEach((id, connection) -> {
            if (event.tripId().equals(connection.tripId())
                    && (event.tripDeleted() || (event.userId().equals(connection.userId())
                    && connection.membership().joinedAt().equals(event.joinedAt())))) {
                reject(id, event.tripDeleted() ? ErrorCode.TRIP_NOT_FOUND : ErrorCode.TRIP_FORBIDDEN);
            }
        });
    }
}
