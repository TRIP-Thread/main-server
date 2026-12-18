package com.tripthread.domain.trip.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.trip.dto.response.TripListItem.LastMessage;
import com.tripthread.domain.trip.dto.response.TripListItem.RegistrationStatus;
import com.tripthread.domain.trip.dto.response.TripListItem.SelectedPlaceRegistration;
import com.tripthread.domain.trip.mapper.TripListMapper;
import com.tripthread.domain.trip.mapper.TripListRow;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TripListServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final Long PLACE_ID = 10L;
    private static final LocalDate DATE = LocalDate.of(2026, 12, 18);

    @Mock
    private TripListMapper tripListMapper;

    @InjectMocks
    private TripListServiceImpl tripListService;

    @ParameterizedTest
    @CsvSource({"-1,20,10", "0,0,10", "0,51,10", "0,20,0", "0,20,-1"})
    void rejectsOutOfRangeQueryBeforeReadingDatabase(int page, int size, Long placeId) {
        assertThatThrownBy(() -> tripListService.findTrips(USER_ID, page, size, placeId))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COMMON_INVALID_INPUT));
        verifyNoInteractions(tripListMapper);
    }

    @Test
    void reportsMissingPlaceBeforeSelectingAnyTrips() {
        assertThatThrownBy(() -> tripListService.findTrips(USER_ID, 0, 20, PLACE_ID))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.PLACE_NOT_FOUND));
        verify(tripListMapper).existsPlace(PLACE_ID);
        verifyNoMoreInteractions(tripListMapper);
    }

    @Test
    void returnsEmptyPageWhenOffsetIsBeyondEnd() {
        when(tripListMapper.countActiveTrips(USER_ID)).thenReturn(2L);

        var result = tripListService.findTrips(USER_ID, Integer.MAX_VALUE, 20, null);

        assertThat(result.items()).isEmpty();
        assertThat(result.totalElements()).isEqualTo(2);
        assertThat(result.hasNext()).isFalse();
        verify(tripListMapper).countActiveTrips(USER_ID);
        verifyNoMoreInteractions(tripListMapper);
    }

    @Test
    void mapsPageOffsetAndRegistrationStates() {
        when(tripListMapper.existsPlace(PLACE_ID)).thenReturn(true);
        when(tripListMapper.countActiveTrips(USER_ID)).thenReturn(7L);
        LocalDateTime messageTime = LocalDateTime.parse("2026-12-18T10:15:00.123");
        when(tripListMapper.selectActiveTripPage(USER_ID, 3, 3, PLACE_ID)).thenReturn(List.of(
                new TripListRow(21L, "제주", DATE, DATE, 2, 3, 11L, "POST_SHARE", null,
                        messageTime, 2, PLACE_ID, 1),
                new TripListRow(20L, "서울", DATE, DATE, 1, 0, null, null, null, null, 0, PLACE_ID, null),
                new TripListRow(19L, "부산", DATE, DATE, 1, 0, null, null, null, null, 0, null, null)
        ));

        var result = tripListService.findTrips(USER_ID, 1, 3, PLACE_ID);

        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.hasNext()).isTrue();
        assertThat(result.items().getFirst().lastMessage()).isEqualTo(new LastMessage(
                11L, "POST_SHARE", "게시물 공유", OffsetDateTime.parse("2026-12-18T10:15:00.123+09:00")
        ));
        assertThat(result.items().getFirst().unreadCount()).isEqualTo(2);
        assertThat(result.items().stream().map(item -> item.selectedPlaceRegistration())).containsExactly(
                new SelectedPlaceRegistration(RegistrationStatus.DAY, 1),
                new SelectedPlaceRegistration(RegistrationStatus.CANDIDATE, null),
                new SelectedPlaceRegistration(RegistrationStatus.UNREGISTERED, null)
        );
    }
}
