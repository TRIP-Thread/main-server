package com.tripthread.domain.trip.mapper;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record TripListRow(
        Long tripId,
        String title,
        LocalDate startDate,
        LocalDate endDate,
        int memberCount,
        long planningVersion,
        Long messageId,
        String messageType,
        String messageContent,
        LocalDateTime messageCreatedAt,
        long unreadCount,
        Long registeredPlaceId,
        Integer dayNumber
) {
}
