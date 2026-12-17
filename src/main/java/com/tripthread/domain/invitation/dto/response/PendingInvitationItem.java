package com.tripthread.domain.invitation.dto.response;

import com.tripthread.domain.invitation.enums.InvitationStatus;
import com.tripthread.domain.user.dto.response.UserSummary;
import java.time.OffsetDateTime;

public record PendingInvitationItem(
        Long invitationId,
        UserSummary invitee,
        UserSummary inviter,
        InvitationStatus status,
        OffsetDateTime requestedAt
) {
}
