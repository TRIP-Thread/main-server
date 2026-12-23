package com.tripthread.domain.invitation.service;

import com.tripthread.domain.invitation.dto.response.InvitationItem;
import com.tripthread.domain.invitation.dto.response.InvitationResponse;
import com.tripthread.domain.invitation.dto.response.PendingInvitationItem;
import com.tripthread.global.response.PageResponse;
import java.util.List;

public interface InvitationService {

    InvitationItem sendInvitation(Long tripId, Long inviterUserId, Long inviteeUserId);

    PageResponse<InvitationItem> findReceivedInvitations(Long userId, int page, int size);

    PageResponse<InvitationItem> findSentInvitations(Long userId, int page, int size);

    /** Returns pending invitations for a trip the caller has already authorized. */
    List<PendingInvitationItem> findPendingInvitationsByTrip(Long tripId);

    InvitationResponse acceptInvitation(Long invitationId, Long userId);

    InvitationResponse rejectInvitation(Long invitationId, Long userId);
}
