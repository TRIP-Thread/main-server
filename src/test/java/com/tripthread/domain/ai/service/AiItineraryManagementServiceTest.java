package com.tripthread.domain.ai.service;

import static com.tripthread.domain.ai.enums.AiItineraryStatus.DRAFT;
import static com.tripthread.domain.ai.enums.AiItineraryStatus.SAVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.ai.dto.AiItinerarySnapshot.Placement;
import com.tripthread.domain.ai.dto.request.SaveAiItineraryRequest;
import com.tripthread.domain.ai.dto.response.AiItineraryDetailResponse.OmittedPlace;
import com.tripthread.domain.ai.enums.AiItineraryStatus;
import com.tripthread.domain.ai.mapper.AiItineraryMapper;
import com.tripthread.domain.ai.mapper.AiItineraryMapper.ItineraryRow;
import com.tripthread.domain.ai.mapper.AiItineraryMapper.PlaceRow;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AiItineraryManagementServiceTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 20);

    @Mock
    private AiItineraryMapper mapper;
    @Mock
    private TripService trips;
    @Mock
    private PlanService plans;
    @InjectMocks
    private AiItineraryManagementServiceImpl service;
    @InjectMocks
    private AiItineraryServiceImpl snapshots;

    @Test
    void locksBeforeCheckingLimitAndDoesNotMutateRejectedDraft() {
        when(mapper.selectById(10L, 30L)).thenReturn(row(DRAFT));
        when(mapper.countSaved(10L)).thenReturn(3);
        assertThatThrownBy(() -> service.saveItinerary(10L, 7L, 30L, null))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_SAVED_LIMIT_EXCEEDED);
                    assertThat(ex.getDetails()).isEqualTo(Map.of("savedCount", 3, "maxSaveLimit", 3));
                });
        var order = inOrder(trips, mapper);
        order.verify(trips).requireActiveMemberForUpdate(10L, 7L);
        order.verify(mapper).selectById(10L, 30L);
        order.verify(mapper).countSaved(10L);
        order.verifyNoMoreInteractions();
        verifyNoInteractions(plans);
    }

    @Test
    void savedItinerarySkipsLimitAndBlankTitleDoesNotChangeAnything() {
        when(mapper.selectById(10L, 30L)).thenReturn(row(SAVED));
        when(plans.getPlan(10L, 7L)).thenReturn(plan());
        var result = service.saveItinerary(10L, 7L, 30L, new SaveAiItineraryRequest(" "));
        assertThat(result.status()).isEqualTo(SAVED);
        assertThat(result.title()).isEqualTo("original");
        assertThat(result.savedAt().getOffset().getTotalSeconds()).isEqualTo(9 * 3600);
        verify(mapper, never()).countSaved(10L);
        verify(mapper, never()).updateSavedTitle(10L, 30L, null);
    }

    @Test
    void includesEmptyDaysAndComputesOmissionsFromBothCandidateAndDayPlaces() {
        when(mapper.selectById(10L, 30L)).thenReturn(row(DRAFT));
        when(plans.getPlan(10L, 7L)).thenReturn(plan());
        when(mapper.selectPlaces(10L, 30L)).thenReturn(List.of(
                new PlaceRow(2, 1, 2L, "B", PlaceCategory.CAFE, "url", null, null, "reason")));
        var result = service.getItinerary(10L, 7L, 30L);
        assertThat(result.savedAt()).isNull();
        assertThat(result.periodMismatch()).isTrue();
        assertThat(result.currentTripDays()).isEqualTo(1);
        assertThat(result.days()).hasSize(3);
        assertThat(result.days().getFirst().places()).isEmpty();
        assertThat(result.days().get(1).places().getFirst().reason()).isEqualTo("reason");
        assertThat(result.days().getLast().places()).isEmpty();
        assertThat(result.omittedPlaces()).extracting(OmittedPlace::placeId).containsExactly(1L, 3L);
    }

    @Test
    void rejectsNonMembersBeforeLookingUpItineraries() {
        when(trips.requireActiveMember(10L, 7L)).thenThrow(new BusinessException(ErrorCode.TRIP_FORBIDDEN));
        when(trips.requireActiveMemberForUpdate(10L, 7L)).thenThrow(new BusinessException(ErrorCode.TRIP_FORBIDDEN));
        assertThatThrownBy(() -> service.getItinerary(10L, 7L, 30L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.getSavedItineraries(10L, 7L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.saveItinerary(10L, 7L, 30L, null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.deleteItinerary(10L, 7L, 30L)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(mapper, plans);
    }

    @Test
    void snapshotKeepsOriginalDaysWithoutReadingTheCurrentPlan() {
        when(mapper.selectById(10L, 30L)).thenReturn(row(DRAFT));
        var placement = new Placement(3, 1, 90L);
        when(mapper.selectPlacements(10L, 30L)).thenReturn(List.of(placement));
        var snapshot = snapshots.getItinerarySnapshot(10L, 30L);
        assertThat(snapshot.status()).isEqualTo(DRAFT);
        assertThat(snapshot.totalDays()).isEqualTo(3);
        assertThat(snapshot.places()).containsExactly(placement);
        assertThatThrownBy(() -> snapshot.places().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> snapshots.getItinerarySnapshot(11L, 30L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_ITINERARY_NOT_FOUND));
        verifyNoInteractions(trips, plans);
    }

    private Optional<ItineraryRow> row(AiItineraryStatus status) {
        LocalDateTime created = START.atStartOfDay();
        return Optional.of(new ItineraryRow(30L, 10L, null, status, "original", 3, null, null,
                status == SAVED ? created.plusMinutes(1) : null, created));
    }

    private PlanResponse plan() {
        var a = new PlanPlace(1L, "A", "CAFE", null, null, null, null, null);
        var b = new PlanPlace(2L, "B", "CAFE", null, null, null, 1, 1);
        var c = new PlanPlace(3L, "C", "CAFE", null, null, null, 1, 2);
        return new PlanResponse(10L, START, START, 1, 0, List.of(a), List.of(new PlanResponse.Day(1, START, List.of(b, c))));
    }
}
