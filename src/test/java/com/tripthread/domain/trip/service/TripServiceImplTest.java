package com.tripthread.domain.trip.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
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
}
