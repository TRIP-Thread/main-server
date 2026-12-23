package com.tripthread.domain.plan.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.plan.client.KakaoRouteClient;
import com.tripthread.domain.plan.dto.response.DayRouteResponse.Leg;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class DayRouteServiceImplTest {
    private final PlanService plans = mock(PlanService.class);
    private final TripService trips = mock(TripService.class);
    private final KakaoRouteClient client = mock(KakaoRouteClient.class);
    private final DayRouteService service = new DayRouteServiceImpl(plans, trips, client);

    private PlanPlace place(int order) {
        return new PlanPlace((long) order, "A", "CAFE", null,
                BigDecimal.valueOf(33), BigDecimal.valueOf(126 + order), 1, order);
    }

    private void givenDay(List<PlanPlace> places) {
        when(plans.getPlan(3L, 7L)).thenReturn(new PlanResponse(3L, null, null, 1, 4,
                List.of(), List.of(new PlanResponse.Day(1, null, places))));
    }

    @Test
    void sumsAllLegsAndRechecksVersionAfterNavigation() {
        var places = List.of(place(1), place(2), place(3));
        givenDay(places);
        when(client.fetch(places)).thenReturn(List.of(
                new Leg(1L, 2L, 100, 50, List.of()), new Leg(2L, 3L, 120, 90, List.of())));
        when(trips.requireActiveMember(3L, 7L)).thenReturn(
                Trip.builder().planningVersion(4).build(), Trip.builder().planningVersion(5).build());
        var route = service.getDayRoute(3L, 7L, 1, 4);
        assertThat(route.distanceMeters()).isEqualTo(220);
        assertThat(route.durationSeconds()).isEqualTo(140);
        assertThatThrownBy(() -> service.getDayRoute(3L, 7L, 1, 4))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PLAN_VERSION_CONFLICT);
                    assertThat(e.getDetails()).containsEntry("currentVersion", 5L);
                });
    }

    @Test
    void rejectsInvalidRequestsBeforeCallingProvider() {
        givenDay(List.of(place(1)));
        assertThatThrownBy(() -> service.getDayRoute(3L, 7L, 1, 4))
                .hasMessage(ErrorCode.PLAN_ROUTE_UNSUPPORTED.getMessage());
        assertThatThrownBy(() -> service.getDayRoute(3L, 7L, 2, 4))
                .hasMessage(ErrorCode.PLAN_INVALID_DAY_NUMBER.getMessage());
        assertThatThrownBy(() -> service.getDayRoute(3L, 7L, 2, 3))
                .hasMessage(ErrorCode.PLAN_VERSION_CONFLICT.getMessage());
        when(plans.getPlan(3L, 8L)).thenThrow(new BusinessException(ErrorCode.TRIP_NOT_FOUND));
        assertThatThrownBy(() -> service.getDayRoute(3L, 8L, 1, 4))
                .hasMessage(ErrorCode.TRIP_NOT_FOUND.getMessage());
        verifyNoInteractions(client);
    }
}
