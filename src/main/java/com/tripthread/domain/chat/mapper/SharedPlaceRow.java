package com.tripthread.domain.chat.mapper;

import java.time.LocalDateTime;

public record SharedPlaceRow(Long placeId, LocalDateTime lastSharedAt) {
}
