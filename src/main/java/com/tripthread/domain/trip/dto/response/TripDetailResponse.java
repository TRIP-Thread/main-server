package com.tripthread.domain.trip.dto.response;

import com.tripthread.domain.invitation.dto.response.PendingInvitationItem;
import com.tripthread.domain.trip.domain.Trip;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public record TripDetailResponse(
        Long tripId,
        String title,
        LocalDate startDate,
        LocalDate endDate,
        long totalDays,
        int memberCount,
        long planningVersion,
        List<Member> members,
        List<PendingInvitationItem> pendingInvitations
) {
    public static TripDetailResponse from(
            Trip trip, List<Member> members, List<PendingInvitationItem> pendingInvitations
    ) {
        return new TripDetailResponse(
                trip.getId(), trip.getTitle(), trip.getStartDate(), trip.getEndDate(), trip.getTotalDays(),
                members.size(), trip.getPlanningVersion(), members, pendingInvitations
        );
    }

    public record Member(Long userId, String nickname, String profileImageUrl, OffsetDateTime joinedAt) {
    }
}
