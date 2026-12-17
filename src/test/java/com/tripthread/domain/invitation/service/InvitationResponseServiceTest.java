package com.tripthread.domain.invitation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.invitation.domain.TripInvitation;
import com.tripthread.domain.invitation.dto.response.InvitationResponse;
import com.tripthread.domain.invitation.enums.InvitationStatus;
import com.tripthread.domain.invitation.mapper.InvitationMapper;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.service.UserSummaryService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InvitationResponseServiceTest {

    private static final long INVITATION_ID = 91L;
    private static final long TRIP_ID = 17L;
    private static final long INVITEE_ID = 42L;

    @Mock
    private InvitationMapper invitationMapper;

    @Mock
    private TripService tripService;

    @Mock
    private UserSummaryService userSummaryService;

    @InjectMocks
    private InvitationServiceImpl invitationService;

    @Test
    void acceptsAndActivatesMembershipAfterLockingTripAndReadingCurrentStatus() {
        stubInvitation(true, InvitationStatus.PENDING);
        when(invitationMapper.updatePendingResponse(eq(INVITATION_ID), eq(InvitationStatus.ACCEPTED), any()))
                .thenReturn(1);

        InvitationResponse response = acceptInvitation();

        assertThat(response.invitationId()).isEqualTo(INVITATION_ID);
        assertThat(response.tripId()).isEqualTo(TRIP_ID);
        assertThat(response.status()).isEqualTo(InvitationStatus.ACCEPTED);
        assertThat(response.respondedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
        InOrder order = inOrder(tripService, invitationMapper);
        order.verify(invitationMapper).findById(INVITATION_ID);
        order.verify(tripService).lockActiveTrip(TRIP_ID);
        order.verify(invitationMapper).findStatusForUpdate(INVITATION_ID);
        order.verify(tripService).confirmInvitationAcceptance(TRIP_ID);
        order.verify(invitationMapper).updatePendingResponse(
                INVITATION_ID, InvitationStatus.ACCEPTED, response.respondedAt().toLocalDateTime()
        );
        order.verify(tripService).activateInvitedMember(eq(TRIP_ID), eq(INVITEE_ID), any(LocalDateTime.class));
    }

    @Test
    void rejectsWithoutActivatingMembership() {
        stubInvitation(true, InvitationStatus.PENDING);
        when(invitationMapper.updatePendingResponse(eq(INVITATION_ID), eq(InvitationStatus.REJECTED), any()))
                .thenReturn(1);

        InvitationResponse response = invitationService.rejectInvitation(INVITATION_ID, INVITEE_ID);

        assertThat(response.status()).isEqualTo(InvitationStatus.REJECTED);
        verify(tripService, never()).activateInvitedMember(any(), any(), any());
    }

    @Test
    void rejectsMissingInvitationOrDifferentInviteeBeforeLocking() {
        assertError(ErrorCode.INV_NOT_FOUND, this::acceptInvitation);
        stubRecipient();
        assertError(ErrorCode.INV_FORBIDDEN, () -> invitationService.rejectInvitation(INVITATION_ID, 7L));
        verify(tripService, never()).lockActiveTrip(any());
        verifyNoInteractions(userSummaryService);
    }

    @Test
    void rejectsPendingInvitationForDeletedTrip() {
        stubInvitation(false, InvitationStatus.PENDING);

        assertError(ErrorCode.INV_TRIP_DELETED, this::acceptInvitation);
        verify(invitationMapper, never()).updatePendingResponse(any(), any(), any());
    }

    @Test
    void reportsCompletedInvitationEvenWhenItsTripIsDeleted() {
        stubInvitation(false, InvitationStatus.REJECTED);

        assertError(ErrorCode.INV_ALREADY_RESPONDED,
                () -> invitationService.rejectInvitation(INVITATION_ID, INVITEE_ID));
        verify(invitationMapper, never()).updatePendingResponse(any(), any(), any());
    }

    @Test
    void withdrawnInviteeCannotRespondWithAnExistingToken() {
        stubInvitation(true, InvitationStatus.PENDING);
        when(userSummaryService.getActiveSummary(INVITEE_ID))
                .thenThrow(new BusinessException(ErrorCode.USER_NOT_FOUND));

        assertError(ErrorCode.AUTH_WITHDRAWN_USER, this::acceptInvitation);
        verify(invitationMapper, never()).updatePendingResponse(any(), any(), any());
    }

    @Test
    void failedConditionalUpdateDoesNotActivateMembership() {
        stubInvitation(true, InvitationStatus.PENDING);

        assertError(ErrorCode.INV_ALREADY_RESPONDED, this::acceptInvitation);
        verify(tripService, never()).activateInvitedMember(any(), any(), any());
    }

    private InvitationResponse acceptInvitation() {
        when(tripService.executeInvitationAcceptance(any()))
                .thenAnswer(invocation -> invocation.<Supplier<InvitationResponse>>getArgument(0).get());
        return invitationService.acceptInvitation(INVITATION_ID, INVITEE_ID);
    }

    private void stubRecipient() {
        when(invitationMapper.findById(INVITATION_ID)).thenReturn(TripInvitation.builder()
                .id(INVITATION_ID)
                .tripId(TRIP_ID)
                .inviteeUserId(INVITEE_ID)
                .build());
    }

    private void stubInvitation(boolean activeTrip, InvitationStatus status) {
        stubRecipient();
        when(tripService.lockActiveTrip(TRIP_ID)).thenReturn(activeTrip);
        when(invitationMapper.findStatusForUpdate(INVITATION_ID)).thenReturn(status);
    }

    private void assertError(ErrorCode expected, Executable action) {
        assertThatThrownBy(action::execute)
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(expected));
    }
}
