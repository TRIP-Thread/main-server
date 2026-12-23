package com.tripthread.domain.trip.mapper;

import java.time.LocalDateTime;

public record TripMemberRow(Long userId, String nickname, String profileImageUrl, LocalDateTime joinedAt) {
}
