package com.tripthread.domain.invitation.domain;

import com.tripthread.domain.invitation.enums.InvitationStatus;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class TripInvitation {

    private Long id;
    private Long tripId;
    private Long inviterUserId;
    private Long inviteeUserId;
    private InvitationStatus status;
    private LocalDateTime createdAt;
}
