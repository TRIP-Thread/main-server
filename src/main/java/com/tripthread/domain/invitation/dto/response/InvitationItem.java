package com.tripthread.domain.invitation.dto.response;

import com.tripthread.domain.invitation.enums.InvitationStatus;
import com.tripthread.domain.user.dto.response.UserSummary;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record InvitationItem(
        Long invitationId,
        Long tripId,
        String tripTitle,
        LocalDate startDate,
        LocalDate endDate,
        UserSummary inviter,
        UserSummary invitee,
        InvitationStatus status,
        OffsetDateTime requestedAt,
        OffsetDateTime respondedAt
) {
}
