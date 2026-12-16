package com.tripthread.domain.invitation.dto.response;

import com.tripthread.domain.invitation.enums.InvitationStatus;
import java.time.OffsetDateTime;

public record InvitationResponse(
        Long invitationId,
        Long tripId,
        InvitationStatus status,
        OffsetDateTime respondedAt
) {
}
