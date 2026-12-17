package com.tripthread.domain.trip.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.response.CreateTripResponse;
import com.tripthread.domain.trip.mapper.TripMapper;
import com.tripthread.domain.trip.mapper.TripMemberMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class TripServiceImplTest {

    private static final long USER_ID = 7L;
    private static final long TRIP_ID = 17L;
    private static final LocalDate TRIP_DATE = LocalDate.of(2026, 12, 18);

    @Mock
    private TripMapper tripMapper;

    @Mock
    private TripMemberMapper tripMemberMapper;

    @Mock
    private TripDepartureCoordinator departureCoordinator;

    @InjectMocks
    private TripServiceImpl tripService;

    @Test
    void createsTripAndRegistersCreatorUsingGeneratedId() {
        doAnswer(invocation -> {
            Trip trip = invocation.getArgument(0);
            assertThat(trip.getCreatedByUserId()).isEqualTo(USER_ID);
            ReflectionTestUtils.setField(trip, "id", TRIP_ID);
            return null;
        }).when(tripMapper).insert(any(Trip.class));

        CreateTripResponse response = tripService.createTrip(
                USER_ID, new CreateTripRequest("  제주 여행  ", TRIP_DATE, TRIP_DATE)
        );

        verify(tripMemberMapper).insert(TRIP_ID, USER_ID);
        assertThat(response).isEqualTo(new CreateTripResponse(
                TRIP_ID, "제주 여행", TRIP_DATE, TRIP_DATE, 1, 1, 0
        ));
    }

    @Test
    void rejectsReversedDatesBeforeInsertingAnything() {
        CreateTripRequest request = new CreateTripRequest("제주 여행", TRIP_DATE, TRIP_DATE.minusDays(1));

        assertThatThrownBy(() -> tripService.createTrip(USER_ID, request))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.TRIP_INVALID_DATE_RANGE));
        verifyNoInteractions(tripMapper, tripMemberMapper);
    }

    @Test
    void requiresAnActiveTripBeforeCheckingMembership() {
        assertThatThrownBy(() -> tripService.requireActiveMember(TRIP_ID, USER_ID))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.TRIP_NOT_FOUND));
        verifyNoInteractions(tripMemberMapper);
    }

    @Test
    void rejectsNonMemberOfAnActiveTrip() {
        when(tripMapper.findActiveById(TRIP_ID)).thenReturn(Trip.builder().id(TRIP_ID).build());

        assertThatThrownBy(() -> tripService.requireActiveMember(TRIP_ID, USER_ID))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.TRIP_FORBIDDEN));
    }

    @Test
    void leavingTripKeepsItActiveWhenAnotherMemberRemains() {
        stubActiveMembership();
        when(tripMemberMapper.findAnyActiveMemberForUpdate(TRIP_ID)).thenReturn(42L);

        tripService.leaveTrip(TRIP_ID, USER_ID);

        verify(tripMemberMapper).markLeft(TRIP_ID, USER_ID);
        verify(tripMapper, never()).softDelete(TRIP_ID);
    }

    @Test
    void lastMemberLeavesAndSoftDeletesTripUnderSameLock() {
        stubActiveMembership();
        when(tripMemberMapper.findAnyActiveMemberForUpdate(TRIP_ID)).thenReturn(null);

        tripService.leaveTrip(TRIP_ID, USER_ID);

        InOrder order = inOrder(tripMapper, tripMemberMapper);
        order.verify(tripMapper).findActiveByIdForUpdate(TRIP_ID);
        order.verify(tripMemberMapper).markLeft(TRIP_ID, USER_ID);
        order.verify(tripMemberMapper).findAnyActiveMemberForUpdate(TRIP_ID);
        order.verify(tripMapper).softDelete(TRIP_ID);
    }

    @Test
    void withdrawalUsesLastMemberRuleInEveryStillActiveTrip() {
        when(tripMemberMapper.findActiveTripIdsByUser(USER_ID)).thenReturn(List.of(TRIP_ID, 18L, 19L));
        when(tripMapper.findActiveByIdForUpdate(TRIP_ID)).thenReturn(Trip.builder().id(TRIP_ID).build());
        when(tripMapper.findActiveByIdForUpdate(18L)).thenReturn(Trip.builder().id(18L).build());
        when(tripMemberMapper.markLeft(TRIP_ID, USER_ID)).thenReturn(1);
        when(tripMemberMapper.markLeft(18L, USER_ID)).thenReturn(1);
        when(tripMemberMapper.findAnyActiveMemberForUpdate(TRIP_ID)).thenReturn(null);
        when(tripMemberMapper.findAnyActiveMemberForUpdate(18L)).thenReturn(42L);

        tripService.leaveAllTripsOnWithdraw(USER_ID);

        InOrder order = inOrder(departureCoordinator, tripMapper);
        order.verify(departureCoordinator).registerDepartureInCurrentTransaction(TRIP_ID, USER_ID);
        order.verify(departureCoordinator).registerDepartureInCurrentTransaction(18L, USER_ID);
        order.verify(departureCoordinator).registerDepartureInCurrentTransaction(19L, USER_ID);
        order.verify(tripMapper).findActiveByIdForUpdate(TRIP_ID);
        verify(tripMapper).softDelete(TRIP_ID);
        verify(tripMapper, never()).softDelete(18L);
        verify(tripMemberMapper, never()).markLeft(19L, USER_ID);
    }

    private void stubActiveMembership() {
        doAnswer(invocation -> {
            invocation.getArgument(2, Runnable.class).run();
            return null;
        }).when(departureCoordinator).executeDeparture(eq(TRIP_ID), eq(USER_ID), any(Runnable.class));
        when(tripMapper.findActiveByIdForUpdate(TRIP_ID)).thenReturn(Trip.builder().id(TRIP_ID).build());
        when(tripMemberMapper.existsActiveMember(TRIP_ID, USER_ID)).thenReturn(true);
        when(tripMemberMapper.markLeft(TRIP_ID, USER_ID)).thenReturn(1);
    }
}
