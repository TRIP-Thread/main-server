package com.tripthread.domain.chat.websocket;

import com.tripthread.domain.trip.dto.response.TripChatMembership;
import com.tripthread.domain.trip.service.TripChatService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ChatConnectionValidator {
    private final JwtTokenProvider tokens;
    private final TripChatService memberships;
    private final ChatSessionRegistry sessions;

    public ChatConnection requireValid(String sessionId) {
        ChatConnection connection = sessions.find(sessionId);
        if (connection == null) {
            throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
        }
        Long tokenUserId = tokens.parseAccessToken(connection.accessToken()).userId();
        TripChatMembership current = memberships.getMembership(connection.tripId(), connection.userId());
        if (!tokenUserId.equals(connection.userId()) || !connection.membership().sameParticipation(current)) {
            throw new BusinessException(ErrorCode.TRIP_FORBIDDEN);
        }
        return connection;
    }
}
