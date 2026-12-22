package com.tripthread.domain.plan.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.ai.dto.AiItinerarySnapshot;
import com.tripthread.domain.ai.dto.AiItinerarySnapshot.Placement;
import com.tripthread.domain.ai.enums.AiItineraryStatus;
import com.tripthread.domain.ai.service.AiItineraryService;
import com.tripthread.domain.place.dto.PlaceSummary;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.plan.domain.PlanPlacement;
import com.tripthread.domain.plan.dto.request.ApplyAiItineraryRequest;
import com.tripthread.domain.plan.mapper.PlanScheduleMapper;
import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PlanAiApplicationServiceTest {
    private static final ApplyAiItineraryRequest REQUEST = new ApplyAiItineraryRequest(301L, 4L);
    @Mock private TripService trips;
    @Mock private PlanScheduleMapper mapper;
    @Mock private AiItineraryService ai;
    @Mock private PlaceService places;
    @InjectMocks private PlanServiceImpl service;

    @Test
    void appliesInSourceOrderWithContinuousVisitsAndKeepsOverflowAsCandidates() {
        Trip locked = trip(4);
        when(trips.requireActiveMemberForUpdate(57L, 7L)).thenReturn(locked);
        when(trips.requireActiveMember(57L, 7L)).thenReturn(trip(5));
        when(ai.getItinerarySnapshot(57L, 301L)).thenReturn(snapshot(List.of(
                new Placement(3, 1, 18L), new Placement(1, 9, 12L), new Placement(1, 2, 10L))));
        when(places.getPlaceSummaries(List.of(10L, 12L, 18L)))
                .thenReturn(Map.of(10L, place(10L), 12L, place(12L), 18L, place(18L)));
        var response = service.applyAiItinerary(57L, 7L, REQUEST);
        assertThat(response.planningVersion()).isEqualTo(5);
        assertThat(response.totalDays()).isEqualTo(2);
        var order = inOrder(trips, ai, places, mapper);
        order.verify(trips).requireActiveMemberForUpdate(57L, 7L);
        order.verify(trips).incrementPlanningVersion(locked, 4);
        order.verify(ai).getItinerarySnapshot(57L, 301L);
        order.verify(places).getPlaceSummaries(List.of(10L, 12L, 18L));
        order.verify(mapper).moveAllDayPlacesToCandidates(57L);
        order.verify(mapper).upsertPlacements(57L, 7L, List.of(
                new PlanPlacement(10L, 1, 1), new PlanPlacement(12L, 1, 2),
                new PlanPlacement(18L, null, null)));
        order.verify(trips).requireActiveMember(57L, 7L);
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"TRIP_FORBIDDEN", "TRIP_NOT_FOUND"})
    void rejectsRoomAccessBeforeVersionOrItineraryQueries(ErrorCode error) {
        when(trips.requireActiveMemberForUpdate(57L, 7L)).thenThrow(new BusinessException(error));
        assertError(() -> service.applyAiItinerary(57L, 7L, REQUEST), error);
        verifyNoInteractions(ai, places, mapper);
    }

    @Test
    void checksVersionBeforeDisclosingMissingItineraryOrPlaceState() {
        Trip locked = trip(5);
        when(trips.requireActiveMemberForUpdate(57L, 7L)).thenReturn(locked);
        when(trips.incrementPlanningVersion(locked, 4))
                .thenThrow(new BusinessException(ErrorCode.PLAN_VERSION_CONFLICT, Map.of("currentVersion", 5L)));
        assertThatThrownBy(() -> service.applyAiItinerary(57L, 7L, REQUEST))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PLAN_VERSION_CONFLICT);
                    assertThat(ex.getDetails()).containsEntry("currentVersion", 5L);
                });
        verifyNoInteractions(ai, places, mapper);
    }

    @Test
    void missingOrWrongRoomItineraryStopsBeforeChangingPlacements() {
        when(trips.requireActiveMemberForUpdate(57L, 7L)).thenReturn(trip(4));
        when(ai.getItinerarySnapshot(57L, 301L))
                .thenThrow(new BusinessException(ErrorCode.AI_ITINERARY_NOT_FOUND));
        assertError(() -> service.applyAiItinerary(57L, 7L, REQUEST), ErrorCode.AI_ITINERARY_NOT_FOUND);
        verifyNoInteractions(places, mapper);
    }

    @Test
    void validatesEvenOverflowPlacesBeforeReplacingAnyDay() {
        when(trips.requireActiveMemberForUpdate(57L, 7L)).thenReturn(trip(4));
        when(ai.getItinerarySnapshot(57L, 301L)).thenReturn(snapshot(
                List.of(new Placement(1, 1, 10L), new Placement(3, 1, 18L))));
        when(places.getPlaceSummaries(List.of(10L, 18L))).thenReturn(Map.of(10L, place(10L)));
        assertError(() -> service.applyAiItinerary(57L, 7L, REQUEST), ErrorCode.PLACE_NOT_FOUND);
        verifyNoInteractions(mapper);
    }

    @Test
    void anEmptySnapshotClearsDaysWithoutSendingEmptyBatchQueries() {
        when(trips.requireActiveMemberForUpdate(57L, 7L)).thenReturn(trip(4));
        when(trips.requireActiveMember(57L, 7L)).thenReturn(trip(5));
        when(ai.getItinerarySnapshot(57L, 301L)).thenReturn(snapshot(List.of()));
        assertThat(service.applyAiItinerary(57L, 7L, REQUEST).planningVersion()).isEqualTo(5);
        verify(mapper).moveAllDayPlacesToCandidates(57L);
        verify(mapper, never()).upsertPlacements(any(), any(), anyList());
        verifyNoInteractions(places);
    }

    @ParameterizedTest
    @MethodSource("corruptPlacements")
    void rejectsCorruptStoredPlacementsInsteadOfWritingInvalidDays(List<Placement> source) {
        when(trips.requireActiveMemberForUpdate(57L, 7L)).thenReturn(trip(4));
        when(ai.getItinerarySnapshot(57L, 301L)).thenReturn(snapshot(source));
        assertError(() -> service.applyAiItinerary(57L, 7L, REQUEST), ErrorCode.COMMON_INTERNAL_ERROR);
        verifyNoInteractions(places, mapper);
    }

    static Stream<List<Placement>> corruptPlacements() {
        return Stream.of(
                List.of(new Placement(0, 1, 10L)), List.of(new Placement(4, 1, 10L)),
                List.of(new Placement(1, 0, 10L)), List.of(new Placement(1, 1, null)),
                List.of(new Placement(1, 1, 10L), new Placement(2, 1, 10L)));
    }

    private Trip trip(long version) {
        LocalDate start = LocalDate.of(2026, 12, 22);
        return Trip.builder().id(57L).startDate(start).endDate(start.plusDays(1)).planningVersion(version).build();
    }

    private AiItinerarySnapshot snapshot(List<Placement> source) {
        return new AiItinerarySnapshot(301L, 57L, AiItineraryStatus.DRAFT, 3, source);
    }

    private PlaceSummary place(long id) {
        return new PlaceSummary(id, "place", PlaceCategory.CAFE, "https://example.test/place.jpg",
                BigDecimal.ONE, BigDecimal.TEN);
    }

    private void assertError(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }
}