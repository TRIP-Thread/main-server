package com.tripthread.domain.trip.event;

import java.time.LocalDateTime;

public record TripMembershipEnded(Long tripId, Long userId, LocalDateTime joinedAt, boolean tripDeleted) {
}
