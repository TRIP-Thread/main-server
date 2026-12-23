package com.tripthread.domain.plan.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.plan.domain.PlanPlacement;
import com.tripthread.domain.plan.dto.DayPlaces;
import com.tripthread.domain.plan.dto.request.AddPlanPlaceRequest;
import com.tripthread.domain.plan.dto.response.AddPlanPlaceResponse;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.mapper.PlanScheduleMapper;
import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PlanServiceImplTest {

    private static final long TRIP_ID = 27L;
    private static final long USER_ID = 7L;
    private static final LocalDate START_DATE = LocalDate.of(2026, 12, 19);

    @Mock
    private TripService tripService;

    @Mock
    private PlanScheduleMapper planScheduleMapper;

    @InjectMocks
    private PlanServiceImpl planService;

    @Test
    void postCourseReadsOnlyOrderedDayIdsWithoutAdvancingVersion() {
        var trip = Trip.builder().id(TRIP_ID).startDate(START_DATE).endDate(START_DATE.plusDays(2))
                .planningVersion(4).build();
        when(tripService.requireActiveMemberForUpdate(TRIP_ID, USER_ID)).thenReturn(trip);
        when(planScheduleMapper.selectDayPlacements(TRIP_ID)).thenReturn(List.of(
                new PlanPlacement(30L, 1, 1), new PlanPlacement(10L, 1, 2), new PlanPlacement(20L, 3, 1)));

        assertThat(planService.getPlanForPostCourse(TRIP_ID, USER_ID, 4L))
                .containsExactly(new DayPlaces(1, List.of(30L, 10L)), new DayPlaces(3, List.of(20L)));
        var order = inOrder(tripService, planScheduleMapper);
        order.verify(tripService).requireActiveMemberForUpdate(TRIP_ID, USER_ID);
        order.verify(planScheduleMapper).selectDayPlacements(TRIP_ID);
        order.verifyNoMoreInteractions();
    }

    @Test
    void stalePostCourseReportsVersionBeforeReadingPlacements() {
        var trip = Trip.builder().id(TRIP_ID).planningVersion(5).build();
        when(tripService.requireActiveMemberForUpdate(TRIP_ID, USER_ID)).thenReturn(trip);
        assertThatThrownBy(() -> planService.getPlanForPostCourse(TRIP_ID, USER_ID, 4L))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.PLAN_VERSION_CONFLICT);
                    assertThat(error.getDetails()).containsEntry("currentVersion", 5L);
                });
        verifyNoInteractions(planScheduleMapper);
    }

    @Test
    void returnsCandidatesAndEveryDayIncludingEmptyDays() {
        LocalDate endDate = START_DATE.plusDays(2);
        var trip = Trip.builder().id(TRIP_ID).startDate(START_DATE).endDate(endDate).planningVersion(4).build();
        var candidate = place(15L, null, null);
        var firstVisit = place(32L, 2, 1);
        var secondVisit = place(22L, 2, 2);
        when(tripService.requireActiveMember(TRIP_ID, USER_ID)).thenReturn(trip);
        when(planScheduleMapper.selectPlaces(TRIP_ID)).thenReturn(List.of(candidate, firstVisit, secondVisit));

        assertThat(planService.getPlan(TRIP_ID, USER_ID)).isEqualTo(new PlanResponse(
                TRIP_ID, START_DATE, endDate, 3, 4, List.of(candidate),
                List.of(
                        new PlanResponse.Day(1, START_DATE, List.of()),
                        new PlanResponse.Day(2, START_DATE.plusDays(1), List.of(firstVisit, secondVisit)),
                        new PlanResponse.Day(3, endDate, List.of())
                )
        ));
    }

    @Test
    void buildsDaysOnAccessWithoutRetainingObjectsForEmptyDays() {
        LocalDate endDate = START_DATE.plusDays(365);
        var trip = Trip.builder().id(TRIP_ID).startDate(START_DATE).endDate(endDate).build();
        var lastVisit = place(32L, 366, 1);
        when(tripService.requireActiveMember(TRIP_ID, USER_ID)).thenReturn(trip);
        when(planScheduleMapper.selectPlaces(TRIP_ID)).thenReturn(List.of(lastVisit));

        PlanResponse plan = planService.getPlan(TRIP_ID, USER_ID);
        List<PlanResponse.Day> days = plan.days();
        PlanResponse.Day first = days.getFirst();
        assertThat(plan.totalDays()).isEqualTo(366);
        assertThat(days).hasSize(366);
        assertThat(first).isEqualTo(new PlanResponse.Day(1, START_DATE, List.of()));
        assertThat(days.getFirst()).isEqualTo(first).isNotSameAs(first);
        assertThat(days.getLast()).isEqualTo(new PlanResponse.Day(366, endDate, List.of(lastVisit)));
    }

    @Test
    void failingMembershipCheckStopsBeforeLookingUpPlaces() {
        when(tripService.requireActiveMember(TRIP_ID, USER_ID))
                .thenThrow(new BusinessException(ErrorCode.TRIP_FORBIDDEN));

        assertThatThrownBy(() -> planService.getPlan(TRIP_ID, USER_ID))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.TRIP_FORBIDDEN));
        verifyNoInteractions(planScheduleMapper);
    }

    @Test
    void checksVersionBeforeCheckingDayOrPlaceState() {
        var trip = Trip.builder().id(TRIP_ID).startDate(START_DATE).endDate(START_DATE).planningVersion(4).build();
        when(tripService.requireActiveMemberForUpdate(TRIP_ID, USER_ID)).thenReturn(trip);
        when(tripService.incrementPlanningVersion(trip, 3))
                .thenThrow(new BusinessException(ErrorCode.PLAN_VERSION_CONFLICT));

        assertThatThrownBy(() -> planService.addPlace(TRIP_ID, USER_ID, new AddPlanPlaceRequest(9L, 99L, 3L)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.PLAN_VERSION_CONFLICT));
        verifyNoInteractions(planScheduleMapper);
    }

    @Test
    void appendsPlaceToDayAfterLockingTripAndComparingVersion() {
        var trip = Trip.builder().id(TRIP_ID).startDate(START_DATE).endDate(START_DATE.plusDays(1)).build();
        when(tripService.requireActiveMemberForUpdate(TRIP_ID, USER_ID)).thenReturn(trip);
        when(tripService.incrementPlanningVersion(trip, 0)).thenReturn(1L);
        when(planScheduleMapper.existsPlace(9L)).thenReturn(true);
        when(planScheduleMapper.nextVisitOrder(TRIP_ID, 2)).thenReturn(3);

        assertThat(planService.addPlace(TRIP_ID, USER_ID, new AddPlanPlaceRequest(9L, 2L, 0L)))
                .isEqualTo(new AddPlanPlaceResponse(9L, AddPlanPlaceResponse.Status.DAY, 2, 3, 1));
        var order = inOrder(tripService, planScheduleMapper);
        order.verify(tripService).requireActiveMemberForUpdate(TRIP_ID, USER_ID);
        order.verify(tripService).incrementPlanningVersion(trip, 0);
        order.verify(planScheduleMapper).existsPlace(9L);
        order.verify(planScheduleMapper).nextVisitOrder(TRIP_ID, 2);
        order.verify(planScheduleMapper).insertPlace(TRIP_ID, 9L, 2, 3, USER_ID);
    }

    private static PlanPlace place(long id, Integer dayNumber, Integer visitOrder) {
        return new PlanPlace(id, "제주 장소", "CAFE", "https://example.test/place.jpg",
                new BigDecimal("33.25"), new BigDecimal("126.50"), dayNumber, visitOrder);
    }
}
