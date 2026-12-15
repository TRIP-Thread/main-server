package com.tripthread.domain.invitation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.invitation.domain.TripInvitation;
import com.tripthread.domain.invitation.dto.response.InvitationItem;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class InvitationServiceImplTest {

    private static final long TRIP_ID = 17L;
    private static final long INVITER_ID = 7L;
    private static final long INVITEE_ID = 42L;
    private static final long INVITATION_ID = 91L;
    private static final UserSummary INVITER = new UserSummary(INVITER_ID, "유진", null);
    private static final UserSummary INVITEE = new UserSummary(INVITEE_ID, "민지", null);
    private static final Trip TRIP = Trip.builder()
            .id(TRIP_ID)
            .title("제주 여행")
            .startDate(LocalDate.of(2026, 12, 18))
            .endDate(LocalDate.of(2026, 12, 20))
            .createdByUserId(1L)
            .build();

    @Mock
    private InvitationMapper invitationMapper;

    @Mock
    private TripService tripService;

    @Mock
    private UserSummaryService userSummaryService;

    @InjectMocks
    private InvitationServiceImpl invitationService;

    @Test
    void activeMemberCanSendPendingInvitationWithoutBeingTripCreator() {
        when(tripService.requireActiveMemberForUpdate(TRIP_ID, INVITER_ID)).thenReturn(TRIP);
        when(userSummaryService.getActiveSummary(INVITER_ID)).thenReturn(INVITER);
        when(userSummaryService.getActiveSummary(INVITEE_ID)).thenReturn(INVITEE);
        doAnswer(invocation -> {
            TripInvitation invitation = invocation.getArgument(0);
            assertThat(invitation.getInviterUserId()).isEqualTo(INVITER_ID);
            assertThat(invitation.getInviteeUserId()).isEqualTo(INVITEE_ID);
            assertThat(invitation.getStatus()).isEqualTo(InvitationStatus.PENDING);
            ReflectionTestUtils.setField(invitation, "id", INVITATION_ID);
            return null;
        }).when(invitationMapper).insert(any(TripInvitation.class));

        InvitationItem response = invitationService.sendInvitation(TRIP_ID, INVITER_ID, INVITEE_ID);

        assertThat(response.invitationId()).isEqualTo(INVITATION_ID);
        assertThat(response.tripTitle()).isEqualTo(TRIP.getTitle());
        assertThat(response.inviter()).isEqualTo(INVITER);
        assertThat(response.invitee()).isEqualTo(INVITEE);
        assertThat(response.status()).isEqualTo(InvitationStatus.PENDING);
        assertThat(response.requestedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
        assertThat(response.respondedAt()).isNull();
    }

    @Test
    void rejectsNonMemberBeforeLookingUpUsersOrPendingInvitations() {
        when(tripService.requireActiveMemberForUpdate(TRIP_ID, INVITER_ID))
                .thenThrow(new BusinessException(ErrorCode.TRIP_FORBIDDEN));

        assertSendFails(INVITEE_ID, ErrorCode.TRIP_FORBIDDEN);
        verifyNoInteractions(userSummaryService, invitationMapper);
    }

    @Test
    void rejectsSelfInvitation() {
        assertSendFails(INVITER_ID, ErrorCode.INV_SELF_NOT_ALLOWED);
        verifyNoInteractions(userSummaryService, invitationMapper);
    }

    @Test
    void rejectsMissingOrWithdrawnInvitee() {
        when(userSummaryService.getActiveSummary(INVITEE_ID))
                .thenThrow(new BusinessException(ErrorCode.USER_NOT_FOUND));

        assertSendFails(INVITEE_ID, ErrorCode.USER_NOT_FOUND);
        verifyNoInteractions(invitationMapper);
    }

    @Test
    void rejectsInviteeWhoIsAlreadyAnActiveMember() {
        when(userSummaryService.getActiveSummary(INVITEE_ID)).thenReturn(INVITEE);
        when(tripService.isActiveMember(TRIP_ID, INVITEE_ID)).thenReturn(true);

        assertSendFails(INVITEE_ID, ErrorCode.INV_ALREADY_MEMBER);
        verifyNoInteractions(invitationMapper);
    }

    @Test
    void rejectsInviteeWithAnExistingPendingInvitation() {
        when(userSummaryService.getActiveSummary(INVITEE_ID)).thenReturn(INVITEE);
        when(invitationMapper.existsPending(TRIP_ID, INVITEE_ID)).thenReturn(true);

        assertSendFails(INVITEE_ID, ErrorCode.INV_ALREADY_PENDING);
        verify(invitationMapper, never()).insert(any());
    }

    @Test
    void mapsDuplicateInsertToPendingInvitationConflict() {
        when(userSummaryService.getActiveSummary(INVITER_ID)).thenReturn(INVITER);
        when(userSummaryService.getActiveSummary(INVITEE_ID)).thenReturn(INVITEE);
        doThrow(new DuplicateKeyException("uk_invitations_pending_guard"))
                .when(invitationMapper).insert(any(TripInvitation.class));

        assertSendFails(INVITEE_ID, ErrorCode.INV_ALREADY_PENDING);
    }

    @Test
    void sentPagePreservesResponseStatusAndInterpretsStoredTimesAsKst() {
        when(invitationMapper.countVisible(INVITER_ID, InvitationListScope.SENT)).thenReturn(3L);
        when(invitationMapper.selectVisiblePage(INVITER_ID, InvitationListScope.SENT, 1L, 1)).thenReturn(List.of(
                new InvitationListRow(INVITATION_ID, TRIP_ID, TRIP.getTitle(), TRIP.getStartDate(), TRIP.getEndDate(),
                        INVITER, INVITEE, InvitationStatus.REJECTED, LocalDateTime.parse("2026-12-14T14:10:00"),
                        LocalDateTime.parse("2026-12-15T12:00:00"))
        ));

        PageResponse<InvitationItem> result = invitationService.findSentInvitations(INVITER_ID, 1, 1);

        assertThat(result.items()).containsExactly(new InvitationItem(
                INVITATION_ID, TRIP_ID, TRIP.getTitle(), TRIP.getStartDate(), TRIP.getEndDate(), INVITER, INVITEE,
                InvitationStatus.REJECTED, OffsetDateTime.parse("2026-12-14T14:10:00+09:00"),
                OffsetDateTime.parse("2026-12-15T12:00:00+09:00")
        ));
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.hasNext()).isTrue();
    }

    @Test
    void receivedPageBeyondTheEndKeepsTheCountAndHasNoNextPage() {
        when(invitationMapper.countVisible(INVITEE_ID, InvitationListScope.RECEIVED)).thenReturn(1L);

        PageResponse<InvitationItem> result = invitationService.findReceivedInvitations(INVITEE_ID, Integer.MAX_VALUE, 50);

        verify(invitationMapper).countVisible(INVITEE_ID, InvitationListScope.RECEIVED);
        verifyNoMoreInteractions(invitationMapper);
        assertThat(result.items()).isEmpty();
        assertThat(result.totalElements()).isEqualTo(1);
        assertThat(result.hasNext()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"-1,20", "0,0", "0,51"})
    void rejectsOutOfRangePagingBeforeQuerying(int page, int size) {
        assertThatThrownBy(() -> invitationService.findReceivedInvitations(INVITEE_ID, page, size))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.COMMON_INVALID_INPUT));
        verifyNoInteractions(invitationMapper);
    }

    private void assertSendFails(long inviteeId, ErrorCode errorCode) {
        assertThatThrownBy(() -> invitationService.sendInvitation(TRIP_ID, INVITER_ID, inviteeId))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }
}
