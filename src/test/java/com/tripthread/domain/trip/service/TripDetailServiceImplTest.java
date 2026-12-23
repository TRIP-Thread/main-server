package com.tripthread.domain.trip.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.invitation.dto.response.PendingInvitationItem;
import com.tripthread.domain.invitation.enums.InvitationStatus;
import com.tripthread.domain.invitation.service.InvitationService;
import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.dto.response.TripDetailResponse;
import com.tripthread.domain.trip.mapper.TripMemberMapper;
import com.tripthread.domain.trip.mapper.TripMemberRow;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TripDetailServiceImplTest {

    private static final long TRIP_ID = 20L;
    private static final long USER_ID = 7L;

    @Mock
    private TripService tripService;

    @Mock
    private TripMemberMapper tripMemberMapper;

    @Mock
    private InvitationService invitationService;

    @InjectMocks
    private TripDetailServiceImpl tripDetailService;

    @Test
    void assemblesTripDetailWithActiveMemberCountAndKstJoinTimes() {
        LocalDate tripDate = LocalDate.of(2026, 12, 18);
        LocalDateTime joinedAt = LocalDateTime.parse("2026-12-17T11:30:05.123");
        var trip = Trip.builder()
                .id(TRIP_ID)
                .title("제주 여행")
                .startDate(tripDate)
                .endDate(tripDate)
                .planningVersion(4)
                .build();
        var invitation = new PendingInvitationItem(
                91L, new UserSummary(14L, "초대 대상", null), new UserSummary(42L, "탈퇴한 사용자", null),
                InvitationStatus.PENDING, OffsetDateTime.parse("2026-12-16T14:20:00+09:00")
        );
        when(tripService.requireActiveMember(TRIP_ID, USER_ID)).thenReturn(trip);
        when(tripMemberMapper.selectActiveMembers(TRIP_ID)).thenReturn(List.of(
                new TripMemberRow(USER_ID, "유진", null, joinedAt),
                new TripMemberRow(8L, "민지", null, joinedAt)
        ));
        when(invitationService.findPendingInvitationsByTrip(TRIP_ID)).thenReturn(List.of(invitation));

        TripDetailResponse response = tripDetailService.getTripDetail(TRIP_ID, USER_ID);

        var expectedJoinTime = OffsetDateTime.parse("2026-12-17T11:30:05.123+09:00");
        assertThat(response).isEqualTo(new TripDetailResponse(
                TRIP_ID, "제주 여행", tripDate, tripDate, 1, 2, 4,
                List.of(
                        new TripDetailResponse.Member(USER_ID, "유진", null, expectedJoinTime),
                        new TripDetailResponse.Member(8L, "민지", null, expectedJoinTime)
                ),
                List.of(invitation)
        ));
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"TRIP_FORBIDDEN", "TRIP_NOT_FOUND"})
    void checksAccessBeforeQueryingMembersOrInvitations(ErrorCode errorCode) {
        when(tripService.requireActiveMember(TRIP_ID, USER_ID)).thenThrow(new BusinessException(errorCode));

        assertThatThrownBy(() -> tripDetailService.getTripDetail(TRIP_ID, USER_ID))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(errorCode));
        verifyNoInteractions(tripMemberMapper, invitationService);
    }
}
