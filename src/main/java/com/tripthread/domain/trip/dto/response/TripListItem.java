package com.tripthread.domain.trip.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record TripListItem(
        Long tripId,
        String title,
        LocalDate startDate,
        LocalDate endDate,
        int memberCount,
        long planningVersion,
        LastMessage lastMessage,
        long unreadCount,
        @JsonInclude(JsonInclude.Include.NON_NULL) SelectedPlaceRegistration selectedPlaceRegistration
) {
    public record LastMessage(
            Long messageId,
            String type,
            String preview,
            @JsonFormat(pattern = "uuuu-MM-dd'T'HH:mm:ss.SSSXXX") OffsetDateTime createdAt
    ) {
    }

    public record SelectedPlaceRegistration(RegistrationStatus status, Integer dayNumber) {
    }

    public enum RegistrationStatus {
        UNREGISTERED,
        CANDIDATE,
        DAY
    }
}
