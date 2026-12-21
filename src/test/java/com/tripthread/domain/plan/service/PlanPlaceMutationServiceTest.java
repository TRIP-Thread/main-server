package com.tripthread.domain.plan.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.plan.domain.PlanPlacement;
import com.tripthread.domain.plan.dto.request.MovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.RemovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.ReorderPlanDayRequest;
import com.tripthread.domain.plan.dto.response.PlanPlaceChangeResponse;
import com.tripthread.domain.plan.dto.response.ReorderPlanDayResponse;
import com.tripthread.domain.plan.mapper.PlanScheduleMapper;
import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;

@ExtendWith(MockitoExtension.class)
class PlanPlaceMutationServiceTest {

    private static final long TRIP_ID = 29L;
    private static final long USER_ID = 7L;
    private static final long PLACE_ID = 12L;
    private final Trip trip = Trip.builder().id(TRIP_ID).startDate(LocalDate.of(2026, 12, 19))
            .endDate(LocalDate.of(2026, 12, 21)).planningVersion(4).build();

    @Mock
    private TripService tripService;
    @Mock
    private PlanScheduleMapper mapper;
    @InjectMocks
    private PlanServiceImpl service;

    @Test
    void movesBetweenDaysAndCompactsTheOriginalDayAfterUpdatingPlacement() {
        stubVersion();
        when(mapper.selectPlacement(TRIP_ID, PLACE_ID)).thenReturn(new PlanPlacement(PLACE_ID, 1, 2));
        when(mapper.nextVisitOrder(TRIP_ID, 2)).thenReturn(3);

        assertThat(service.movePlace(TRIP_ID, USER_ID, PLACE_ID, new MovePlanPlaceRequest(2L, 4L)))
                .isEqualTo(new PlanPlaceChangeResponse(PLACE_ID, PlanPlaceChangeResponse.Status.DAY, 2, 3, 5));
        var order = inOrder(tripService, mapper);
        order.verify(tripService).requireActiveMemberForUpdate(TRIP_ID, USER_ID);
        order.verify(tripService).incrementPlanningVersion(trip, 4L);
        order.verify(mapper).selectPlacement(TRIP_ID, PLACE_ID);
        order.verify(mapper).nextVisitOrder(TRIP_ID, 2);
        order.verify(mapper).updatePlacement(TRIP_ID, PLACE_ID, 2, 3);
        order.verify(mapper).compactVisitOrders(TRIP_ID, 1, 2);
    }

    @Test
    void movesCandidateToTheEndOfDay() {
        stubVersion();
        when(mapper.selectPlacement(TRIP_ID, PLACE_ID)).thenReturn(new PlanPlacement(PLACE_ID, null, null));
        when(mapper.nextVisitOrder(TRIP_ID, 1)).thenReturn(1);

        assertThat(service.movePlace(TRIP_ID, USER_ID, PLACE_ID, new MovePlanPlaceRequest(1L, 4L)))
                .isEqualTo(new PlanPlaceChangeResponse(PLACE_ID, PlanPlaceChangeResponse.Status.DAY, 1, 1, 5));
        verify(mapper, never()).compactVisitOrders(TRIP_ID, 1, 1);
    }

    @Test
    void movesDayPlaceToCandidate() {
        stubVersion();
        when(mapper.selectPlacement(TRIP_ID, PLACE_ID)).thenReturn(new PlanPlacement(PLACE_ID, 1, 2));

        assertThat(service.movePlace(TRIP_ID, USER_ID, PLACE_ID, new MovePlanPlaceRequest(null, 4L)))
                .isEqualTo(new PlanPlaceChangeResponse(
                        PLACE_ID, PlanPlaceChangeResponse.Status.CANDIDATE, null, null, 5));
        verify(mapper).updatePlacement(TRIP_ID, PLACE_ID, null, null);
        verify(mapper).compactVisitOrders(TRIP_ID, 1, 2);
    }

    @Test
    void rejectsSameLocationAndUnregisteredPlaces() {
        stubVersion();
        when(mapper.selectPlacement(TRIP_ID, PLACE_ID)).thenReturn(new PlanPlacement(PLACE_ID, null, null));
        assertError(() -> service.movePlace(TRIP_ID, USER_ID, PLACE_ID, new MovePlanPlaceRequest(null, 4L)),
                ErrorCode.COMMON_INVALID_INPUT);
        when(mapper.selectPlacement(TRIP_ID, PLACE_ID)).thenReturn(new PlanPlacement(PLACE_ID, 1, 1));
        assertError(() -> service.movePlace(TRIP_ID, USER_ID, PLACE_ID, new MovePlanPlaceRequest(1L, 4L)),
                ErrorCode.COMMON_INVALID_INPUT);
        when(mapper.selectPlacement(TRIP_ID, PLACE_ID)).thenReturn(null);
        assertError(() -> service.movePlace(TRIP_ID, USER_ID, PLACE_ID, new MovePlanPlaceRequest(2L, 4L)),
                ErrorCode.PLAN_PLACE_NOT_FOUND);
    }

    @Test
    void rejectsOutOfRangeDaysIncludingValuesBeyondIntegerRange() {
        stubVersion();
        for (long day : new long[]{0, -1, 4, Long.MAX_VALUE}) {
            assertError(() -> service.movePlace(TRIP_ID, USER_ID, PLACE_ID, new MovePlanPlaceRequest(day, 4L)),
                    ErrorCode.PLAN_INVALID_DAY_NUMBER);
        }
        verifyNoInteractions(mapper);
    }

    @Test
    void rejectsStaleVersionBeforeCheckingDayOrPlacement() {
        when(tripService.requireActiveMemberForUpdate(TRIP_ID, USER_ID)).thenReturn(trip);
        when(tripService.incrementPlanningVersion(trip, 3L))
                .thenThrow(new BusinessException(ErrorCode.PLAN_VERSION_CONFLICT));
        assertError(() -> service.movePlace(TRIP_ID, USER_ID, PLACE_ID, new MovePlanPlaceRequest(99L, 3L)),
                ErrorCode.PLAN_VERSION_CONFLICT);
        verifyNoInteractions(mapper);
    }

    @Test
    void rejectsNonMemberBeforeCheckingVersionOrPlacement() {
        when(tripService.requireActiveMemberForUpdate(TRIP_ID, USER_ID))
                .thenThrow(new BusinessException(ErrorCode.TRIP_FORBIDDEN));
        assertError(() -> service.movePlace(TRIP_ID, USER_ID, PLACE_ID, new MovePlanPlaceRequest(2L, 4L)),
                ErrorCode.TRIP_FORBIDDEN);
        verifyNoInteractions(mapper);
        verify(tripService, never()).incrementPlanningVersion(trip, 4L);
    }

    @Test
    void removesDayPlaceToCandidateWithoutDeletingRegistration() {
        stubVersion();
        when(mapper.selectPlacement(TRIP_ID, PLACE_ID)).thenReturn(new PlanPlacement(PLACE_ID, 1, 2));
        assertThat(service.removePlace(TRIP_ID, USER_ID, PLACE_ID, new RemovePlanPlaceRequest(4L)))
                .isEqualTo(new PlanPlaceChangeResponse(
                        PLACE_ID, PlanPlaceChangeResponse.Status.CANDIDATE, null, null, 5));
        verify(mapper).updatePlacement(TRIP_ID, PLACE_ID, null, null);
        verify(mapper).compactVisitOrders(TRIP_ID, 1, 2);
        verify(mapper, never()).deletePlacement(TRIP_ID, PLACE_ID);
    }

    @Test
    void removesCandidateRegistration() {
        stubVersion();
        when(mapper.selectPlacement(TRIP_ID, PLACE_ID)).thenReturn(new PlanPlacement(PLACE_ID, null, null));
        assertThat(service.removePlace(TRIP_ID, USER_ID, PLACE_ID, new RemovePlanPlaceRequest(4L)))
                .isEqualTo(new PlanPlaceChangeResponse(
                        PLACE_ID, PlanPlaceChangeResponse.Status.UNREGISTERED, null, null, 5));
        verify(mapper).deletePlacement(TRIP_ID, PLACE_ID);
        verify(mapper, never()).updatePlacement(TRIP_ID, PLACE_ID, null, null);
    }

    @Test
    void removalChecksVersionBeforePlacement() {
        when(tripService.requireActiveMemberForUpdate(TRIP_ID, USER_ID)).thenReturn(trip);
        when(tripService.incrementPlanningVersion(trip, 3L))
                .thenThrow(new BusinessException(ErrorCode.PLAN_VERSION_CONFLICT));
        assertError(() -> service.removePlace(TRIP_ID, USER_ID, PLACE_ID, new RemovePlanPlaceRequest(3L)),
                ErrorCode.PLAN_VERSION_CONFLICT);
        verifyNoInteractions(mapper);
    }

    @Test
    void rejectsRemovingUnregisteredPlace() {
        stubVersion();
        assertError(() -> service.removePlace(TRIP_ID, USER_ID, PLACE_ID, new RemovePlanPlaceRequest(4L)),
                ErrorCode.PLAN_PLACE_NOT_FOUND);
        verify(mapper, never()).deletePlacement(TRIP_ID, PLACE_ID);
    }

    @Test
    void reordersOnlyAnExactPermutationOfTheCurrentDay() {
        stubVersion();
        when(mapper.selectDayPlaceIds(TRIP_ID, 1)).thenReturn(List.of(12L, 18L, 24L));
        var desired = List.of(24L, 12L, 18L);
        assertThat(service.reorderDay(TRIP_ID, USER_ID, 1L, new ReorderPlanDayRequest(desired, 4L)))
                .isEqualTo(new ReorderPlanDayResponse(1, desired, 5));
        verify(mapper).updateVisitOrders(TRIP_ID, 1, desired);
    }

    @Test
    void rejectsDuplicateMissingAndForeignPlaceIds() {
        stubVersion();
        when(mapper.selectDayPlaceIds(TRIP_ID, 1)).thenReturn(List.of(12L, 18L, 24L));
        for (List<Long> ids : List.of(List.of(12L, 12L, 24L), List.of(12L, 18L), List.of(12L, 18L, 99L))) {
            assertError(() -> service.reorderDay(TRIP_ID, USER_ID, 1L, new ReorderPlanDayRequest(ids, 4L)),
                    ErrorCode.COMMON_INVALID_INPUT);
            verify(mapper, never()).updateVisitOrders(TRIP_ID, 1, ids);
        }
    }

    @Test
    void acceptsEmptyDayWithoutGeneratingEmptyCaseSql() {
        stubVersion();
        when(mapper.selectDayPlaceIds(TRIP_ID, 1)).thenReturn(List.of());
        assertThat(service.reorderDay(TRIP_ID, USER_ID, 1L, new ReorderPlanDayRequest(List.of(), 4L)))
                .isEqualTo(new ReorderPlanDayResponse(1, List.of(), 5));
        verify(mapper, never()).updateVisitOrders(TRIP_ID, 1, List.of());
    }

    @Test
    void orderChecksVersionBeforeDayRangeOrCurrentState() {
        when(tripService.requireActiveMemberForUpdate(TRIP_ID, USER_ID)).thenReturn(trip);
        when(tripService.incrementPlanningVersion(trip, 3L))
                .thenThrow(new BusinessException(ErrorCode.PLAN_VERSION_CONFLICT));
        assertError(() -> service.reorderDay(TRIP_ID, USER_ID, 99L, new ReorderPlanDayRequest(List.of(), 3L)),
                ErrorCode.PLAN_VERSION_CONFLICT);
        verifyNoInteractions(mapper);
    }

    private void stubVersion() {
        when(tripService.requireActiveMemberForUpdate(TRIP_ID, USER_ID)).thenReturn(trip);
        when(tripService.incrementPlanningVersion(trip, 4L)).thenReturn(5L);
    }

    private void assertError(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }
}
