package com.tripthread.domain.invitation.service;

import com.tripthread.domain.invitation.dto.response.InvitationItem;
import com.tripthread.global.response.PageResponse;

public interface InvitationService {

    InvitationItem sendInvitation(Long tripId, Long inviterUserId, Long inviteeUserId);

    PageResponse<InvitationItem> findReceivedInvitations(Long userId, int page, int size);

    PageResponse<InvitationItem> findSentInvitations(Long userId, int page, int size);
}
