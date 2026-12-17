package com.tripthread.domain.invitation.mapper;

import com.tripthread.domain.invitation.enums.InvitationStatus;
import com.tripthread.domain.user.dto.response.UserSummary;
import java.time.LocalDateTime;

public record PendingInvitationRow(
        Long invitationId,
        UserSummary invitee,
        UserSummary inviter,
        InvitationStatus status,
        LocalDateTime requestedAt
) {
}
