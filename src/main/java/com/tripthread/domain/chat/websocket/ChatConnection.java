package com.tripthread.domain.chat.websocket;

import com.tripthread.domain.trip.dto.response.TripChatMembership;
import java.security.Principal;

public record ChatConnection(
        Long tripId, Long userId, String accessToken, TripChatMembership membership
) implements Principal {
    @Override
    public String getName() {
        return userId.toString();
    }
}
