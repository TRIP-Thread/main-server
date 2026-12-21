package com.tripthread.domain.trip.dto.response;

import java.time.LocalDateTime;
import java.util.Objects;

public record TripChatMembership(
        Long userId, LocalDateTime joinedAt, Long joinedAfterMessageId, Long lastReadMessageId
) {
    public boolean sameParticipation(TripChatMembership other) {
        return other != null && Objects.equals(userId, other.userId)
                && Objects.equals(joinedAt, other.joinedAt)
                && Objects.equals(joinedAfterMessageId, other.joinedAfterMessageId);
    }

    public boolean canReceive(long messageId) {
        return joinedAfterMessageId == null || messageId > joinedAfterMessageId;
    }
}
