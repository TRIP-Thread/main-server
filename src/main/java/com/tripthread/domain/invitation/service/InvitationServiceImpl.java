package com.tripthread.domain.invitation.service;

import com.tripthread.domain.invitation.domain.TripInvitation;
import com.tripthread.domain.invitation.dto.response.InvitationItem;
import com.tripthread.domain.invitation.dto.response.InvitationResponse;
import com.tripthread.domain.invitation.dto.response.PendingInvitationItem;
import com.tripthread.domain.invitation.enums.InvitationListScope;
import com.tripthread.domain.invitation.enums.InvitationStatus;
import com.tripthread.domain.invitation.mapper.InvitationListRow;
import com.tripthread.domain.invitation.mapper.InvitationMapper;
import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.domain.user.service.UserSummaryService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.response.PageResponse;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class InvitationServiceImpl implements InvitationService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final int MAX_PAGE_SIZE = 50;

    private final InvitationMapper invitationMapper;
    private final TripService tripService;
    private final UserSummaryService userSummaryService;

    @Override
    @Transactional
    public InvitationItem sendInvitation(Long tripId, Long inviterUserId, Long inviteeUserId) {
        Trip trip = tripService.requireActiveMemberForUpdate(tripId, inviterUserId);
        if (inviterUserId.equals(inviteeUserId)) {
            throw new BusinessException(ErrorCode.INV_SELF_NOT_ALLOWED);
        }

        UserSummary invitee = userSummaryService.getActiveSummary(inviteeUserId);
        if (tripService.isActiveMember(tripId, inviteeUserId)) {
            throw new BusinessException(ErrorCode.INV_ALREADY_MEMBER);
        }
        if (invitationMapper.existsPending(tripId, inviteeUserId)) {
            throw new BusinessException(ErrorCode.INV_ALREADY_PENDING);
        }

        UserSummary inviter = userSummaryService.getActiveSummary(inviterUserId);
        OffsetDateTime requestedAt = OffsetDateTime.now(KST).truncatedTo(ChronoUnit.SECONDS);
        TripInvitation invitation = TripInvitation.builder()
                .tripId(tripId)
                .inviterUserId(inviterUserId)
                .inviteeUserId(inviteeUserId)
                .status(InvitationStatus.PENDING)
                .createdAt(requestedAt.toLocalDateTime())
                .build();
        try {
            invitationMapper.insert(invitation);
        } catch (DuplicateKeyException exception) {
            // The database generates the primary key. A duplicate here comes from pending_guard.
            throw new BusinessException(ErrorCode.INV_ALREADY_PENDING);
        }

        return new InvitationItem(
                invitation.getId(), tripId, trip.getTitle(), trip.getStartDate(), trip.getEndDate(),
                inviter, invitee, invitation.getStatus(), requestedAt, null
        );
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResponse<InvitationItem> findReceivedInvitations(Long userId, int page, int size) {
        return findInvitations(userId, InvitationListScope.RECEIVED, page, size);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResponse<InvitationItem> findSentInvitations(Long userId, int page, int size) {
        return findInvitations(userId, InvitationListScope.SENT, page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PendingInvitationItem> findPendingInvitationsByTrip(Long tripId) {
        return invitationMapper.selectPendingByTripId(tripId).stream()
                .map(row -> new PendingInvitationItem(
                        row.invitationId(), row.invitee(), row.inviter(), row.status(),
                        row.requestedAt().atZone(KST).toOffsetDateTime()
                ))
                .toList();
    }

    @Override
    public InvitationResponse acceptInvitation(Long invitationId, Long userId) {
        return tripService.executeInvitationAcceptance(
                () -> respondToInvitation(invitationId, userId, InvitationStatus.ACCEPTED)
        );
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InvitationResponse rejectInvitation(Long invitationId, Long userId) {
        return respondToInvitation(invitationId, userId, InvitationStatus.REJECTED);
    }

    private InvitationResponse respondToInvitation(Long invitationId, Long userId, InvitationStatus responseStatus) {
        TripInvitation invitation = invitationMapper.findById(invitationId);
        if (invitation == null) {
            throw new BusinessException(ErrorCode.INV_NOT_FOUND);
        }
        if (!userId.equals(invitation.getInviteeUserId())) {
            throw new BusinessException(ErrorCode.INV_FORBIDDEN);
        }

        Long tripId = invitation.getTripId();
        // The initial read identifies the room. Read the current status after taking the room lock.
        boolean activeTrip = tripService.lockActiveTrip(tripId);
        InvitationStatus currentStatus = invitationMapper.findStatusForUpdate(invitationId);
        if (currentStatus == null) {
            throw new BusinessException(ErrorCode.INV_NOT_FOUND);
        }
        if (currentStatus != InvitationStatus.PENDING) {
            throw new BusinessException(ErrorCode.INV_ALREADY_RESPONDED);
        }
        if (!activeTrip) {
            throw new BusinessException(ErrorCode.INV_TRIP_DELETED);
        }
        requireActiveInvitee(userId);

        if (responseStatus == InvitationStatus.ACCEPTED) {
            tripService.confirmInvitationAcceptance(tripId);
        }
        OffsetDateTime now = OffsetDateTime.now(KST);
        OffsetDateTime respondedAt = now.truncatedTo(ChronoUnit.SECONDS);
        if (invitationMapper.updatePendingResponse(invitationId, responseStatus, respondedAt.toLocalDateTime()) == 0) {
            throw new BusinessException(ErrorCode.INV_ALREADY_RESPONDED);
        }
        if (responseStatus == InvitationStatus.ACCEPTED) {
            tripService.activateInvitedMember(tripId, userId, now.truncatedTo(ChronoUnit.MILLIS).toLocalDateTime());
        }
        return new InvitationResponse(invitationId, tripId, responseStatus, respondedAt);
    }

    private void requireActiveInvitee(Long userId) {
        try {
            userSummaryService.getActiveSummary(userId);
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.USER_NOT_FOUND) {
                throw new BusinessException(ErrorCode.AUTH_WITHDRAWN_USER);
            }
            throw exception;
        }
    }

    private PageResponse<InvitationItem> findInvitations(Long userId, InvitationListScope scope, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }

        long totalElements = invitationMapper.countVisible(userId, scope);
        long offset = (long) page * size;
        if (offset >= totalElements) {
            return PageResponse.of(List.of(), page, size, totalElements);
        }

        List<InvitationItem> items = invitationMapper.selectVisiblePage(userId, scope, offset, size).stream()
                .map(InvitationServiceImpl::toInvitationItem)
                .toList();
        return PageResponse.of(items, page, size, totalElements);
    }

    private static InvitationItem toInvitationItem(InvitationListRow row) {
        OffsetDateTime respondedAt = row.respondedAt() == null ? null : row.respondedAt().atZone(KST).toOffsetDateTime();
        return new InvitationItem(
                row.invitationId(), row.tripId(), row.tripTitle(), row.startDate(), row.endDate(),
                row.inviter(), row.invitee(), row.status(), row.requestedAt().atZone(KST).toOffsetDateTime(), respondedAt
        );
    }
}
