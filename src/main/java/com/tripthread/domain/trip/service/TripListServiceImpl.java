package com.tripthread.domain.trip.service;

import com.tripthread.domain.trip.dto.response.TripListItem;
import com.tripthread.domain.trip.dto.response.TripListItem.LastMessage;
import com.tripthread.domain.trip.dto.response.TripListItem.RegistrationStatus;
import com.tripthread.domain.trip.dto.response.TripListItem.SelectedPlaceRegistration;
import com.tripthread.domain.trip.mapper.TripListMapper;
import com.tripthread.domain.trip.mapper.TripListRow;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.response.PageResponse;
import java.time.ZoneId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TripListServiceImpl implements TripListService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final TripListMapper tripListMapper;

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResponse<TripListItem> findTrips(Long userId, int page, int size, Long placeId) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (placeId != null && placeId <= 0)) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }
        if (placeId != null && !tripListMapper.existsPlace(placeId)) {
            throw new BusinessException(ErrorCode.PLACE_NOT_FOUND);
        }

        long totalElements = tripListMapper.countActiveTrips(userId);
        long offset = (long) page * size;
        if (offset >= totalElements) {
            return PageResponse.of(List.of(), page, size, totalElements);
        }

        List<TripListItem> items = tripListMapper.selectActiveTripPage(userId, offset, size, placeId).stream()
                .map(row -> new TripListItem(
                        row.tripId(), row.title(), row.startDate(), row.endDate(), row.memberCount(),
                        row.planningVersion(), lastMessage(row), row.unreadCount(),
                        placeId == null ? null : selectedPlaceRegistration(row)
                ))
                .toList();
        return PageResponse.of(items, page, size, totalElements);
    }

    private static LastMessage lastMessage(TripListRow row) {
        if (row.messageId() == null) {
            return null;
        }
        String preview = switch (row.messageType()) {
            case "TEXT" -> row.messageContent();
            case "PLACE_SHARE" -> "장소 공유";
            case "POST_SHARE" -> "게시물 공유";
            default -> null;
        };
        return new LastMessage(
                row.messageId(), row.messageType(), preview, row.messageCreatedAt().atZone(KST).toOffsetDateTime()
        );
    }

    private static SelectedPlaceRegistration selectedPlaceRegistration(TripListRow row) {
        if (row.registeredPlaceId() == null) {
            return new SelectedPlaceRegistration(RegistrationStatus.UNREGISTERED, null);
        }
        if (row.dayNumber() == null) {
            return new SelectedPlaceRegistration(RegistrationStatus.CANDIDATE, null);
        }
        return new SelectedPlaceRegistration(RegistrationStatus.DAY, row.dayNumber());
    }
}
