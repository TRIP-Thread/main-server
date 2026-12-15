package com.tripthread.domain.invitation.mapper;

import com.tripthread.domain.invitation.enums.InvitationStatus;
import com.tripthread.domain.user.dto.response.UserSummary;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record InvitationListRow(
        Long invitationId,
        Long tripId,
        String tripTitle,
        LocalDate startDate,
        LocalDate endDate,
        UserSummary inviter,
        UserSummary invitee,
        InvitationStatus status,
        LocalDateTime requestedAt,
        LocalDateTime respondedAt
) {
}
