package com.tripthread.domain.invitation.service;

import com.tripthread.domain.invitation.dto.response.InvitationItem;

public interface InvitationService {

    InvitationItem sendInvitation(Long tripId, Long inviterUserId, Long inviteeUserId);
}
