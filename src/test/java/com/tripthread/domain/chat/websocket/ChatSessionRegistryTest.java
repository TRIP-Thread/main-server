package com.tripthread.domain.chat.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tripthread.domain.trip.dto.response.TripChatMembership;
import com.tripthread.domain.trip.event.TripMembershipEnded;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

class ChatSessionRegistryTest {
    private final ObjectMapper json = mock(ObjectMapper.class);
    private final ChatSessionRegistry registry = new ChatSessionRegistry(json);
    private final LocalDateTime oldJoin = LocalDateTime.of(2026, 12, 21, 12, 0);

    @Test
    void delayedDepartureEventClosesOnlyTheEndedParticipation() throws Exception {
        when(json.writeValueAsString(any())).thenReturn("{}");
        WebSocketSession old = socket("old", 33L, 7L, oldJoin);
        WebSocketSession rejoined = socket("new", 33L, 7L, oldJoin.plusSeconds(1));
        WebSocketSession otherRoom = socket("other", 34L, 7L, oldJoin);
        registry.onMembershipEnded(new TripMembershipEnded(33L, 7L, oldJoin, false));
        verify(old).close(CloseStatus.POLICY_VIOLATION);
        verify(rejoined, never()).close(any());
        verify(otherRoom, never()).close(any());
        assertThat(registry.find("old")).isNull();
        assertThat(registry.find("new")).isNotNull();
    }

    @Test
    void deletingTripClosesAllItsSessionsAndPreservesOtherRooms() throws Exception {
        when(json.writeValueAsString(any())).thenReturn("{}");
        WebSocketSession first = socket("first", 33L, 7L, oldJoin);
        WebSocketSession second = socket("second", 33L, 8L, oldJoin);
        WebSocketSession other = socket("other", 34L, 7L, oldJoin);
        registry.onMembershipEnded(new TripMembershipEnded(33L, 7L, oldJoin, true));
        verify(first).close(CloseStatus.POLICY_VIOLATION);
        verify(second).close(CloseStatus.POLICY_VIOLATION);
        verify(other, never()).close(any());
    }

    @Test
    void closesTheSocketEvenWhenSendingTheErrorFrameFails() throws Exception {
        when(json.writeValueAsString(any())).thenReturn("{}");
        WebSocketSession socket = socket("failed", 33L, 7L, oldJoin);
        doThrow(new IllegalStateException("concurrent transport write")).when(socket).sendMessage(any());
        registry.reject("failed", com.tripthread.global.error.ErrorCode.TRIP_FORBIDDEN);
        verify(socket).close(CloseStatus.POLICY_VIOLATION);
        assertThat(registry.find("failed")).isNull();
    }

    private WebSocketSession socket(String id, long tripId, long userId, LocalDateTime joined) {
        WebSocketSession socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn(id);
        when(socket.isOpen()).thenReturn(true);
        registry.register(socket);
        registry.bind(id, new ChatConnection(tripId, userId, "token",
                new TripChatMembership(userId, joined, null, null)));
        return socket;
    }
}
