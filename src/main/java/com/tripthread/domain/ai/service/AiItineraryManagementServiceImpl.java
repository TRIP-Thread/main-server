package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.dto.request.SaveAiItineraryRequest;
import com.tripthread.domain.ai.dto.response.AiItineraryDetailResponse;
import com.tripthread.domain.ai.dto.response.AiItineraryDetailResponse.ItineraryDay;
import com.tripthread.domain.ai.dto.response.AiItineraryDetailResponse.ItineraryPlace;
import com.tripthread.domain.ai.dto.response.AiItineraryDetailResponse.OmittedPlace;
import com.tripthread.domain.ai.dto.response.AiItineraryListResponse;
import com.tripthread.domain.ai.dto.response.AiItineraryListResponse.SavedItinerary;
import com.tripthread.domain.ai.enums.AiItineraryStatus;
import com.tripthread.domain.ai.mapper.AiItineraryMapper;
import com.tripthread.domain.ai.mapper.AiItineraryMapper.ItineraryRow;
import com.tripthread.domain.ai.mapper.AiItineraryMapper.PlaceRow;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AiItineraryManagementServiceImpl implements AiItineraryManagementService {

    private static final int MAX_SAVE_LIMIT = 3;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final TripService tripService;
    private final PlanService planService;
    private final AiItineraryMapper mapper;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AiItineraryDetailResponse saveItinerary(
            Long tripId, Long userId, Long aiItineraryId, SaveAiItineraryRequest request
    ) {
        tripService.requireActiveMemberForUpdate(tripId, userId);
        ItineraryRow row = requireItinerary(tripId, aiItineraryId);
        String title = request == null ? null : request.title();
        if (row.status() == AiItineraryStatus.SAVED) {
            if (title == null || title.equals(row.title())) {
                return detail(row, userId);
            }
            mapper.updateSavedTitle(tripId, aiItineraryId, title);
        } else {
            int savedCount = mapper.countSaved(tripId);
            if (savedCount >= MAX_SAVE_LIMIT) {
                throw new BusinessException(ErrorCode.AI_SAVED_LIMIT_EXCEEDED,
                        Map.of("savedCount", savedCount, "maxSaveLimit", MAX_SAVE_LIMIT));
            }
            if (mapper.updateDraftToSaved(tripId, aiItineraryId, userId, title) == 0) {
                throw new BusinessException(ErrorCode.AI_ITINERARY_NOT_FOUND);
            }
        }
        return detail(requireItinerary(tripId, aiItineraryId), userId);
    }

    @Override
    public AiItineraryListResponse getSavedItineraries(Long tripId, Long userId) {
        long currentDays = tripService.requireActiveMember(tripId, userId).getTotalDays();
        List<SavedItinerary> items = mapper.selectSavedList(tripId, MAX_SAVE_LIMIT).stream()
                .map(row -> new SavedItinerary(row.aiItineraryId(), row.title(), row.totalDays(),
                        row.totalDays() != currentDays, row.placeCount(), row.summaryReason(), row.savedByNickname(),
                        atSeoul(row.savedAt()), atSeoul(row.createdAt())))
                .toList();
        return new AiItineraryListResponse(tripId, items.size(), MAX_SAVE_LIMIT, currentDays, items);
    }

    @Override
    public AiItineraryDetailResponse getItinerary(Long tripId, Long userId, Long aiItineraryId) {
        tripService.requireActiveMember(tripId, userId);
        return detail(requireItinerary(tripId, aiItineraryId), userId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteItinerary(Long tripId, Long userId, Long aiItineraryId) {
        tripService.requireActiveMemberForUpdate(tripId, userId);
        if (mapper.deleteSaved(tripId, aiItineraryId) == 0) {
            throw new BusinessException(ErrorCode.AI_ITINERARY_NOT_FOUND);
        }
    }

    private ItineraryRow requireItinerary(Long tripId, Long aiItineraryId) {
        return mapper.selectById(tripId, aiItineraryId)
                .orElseThrow(() -> new BusinessException(ErrorCode.AI_ITINERARY_NOT_FOUND));
    }

    private AiItineraryDetailResponse detail(ItineraryRow row, Long userId) {
        PlanResponse plan = planService.getPlan(row.tripId(), userId);
        List<PlaceRow> places = mapper.selectPlaces(row.tripId(), row.aiItineraryId());
        Map<Integer, List<ItineraryPlace>> byDay = new HashMap<>();
        Set<Long> included = new HashSet<>();
        for (PlaceRow place : places) {
            included.add(place.placeId());
            byDay.computeIfAbsent(place.dayNumber(), day -> new ArrayList<>()).add(new ItineraryPlace(
                    place.placeId(), place.name(), place.category(), place.thumbnailUrl(), place.latitude(),
                    place.longitude(), place.visitOrder(), place.reason()));
        }
        List<ItineraryDay> days = IntStream.rangeClosed(1, row.totalDays())
                .mapToObj(day -> new ItineraryDay(day, byDay.getOrDefault(day, List.of())))
                .toList();
        List<OmittedPlace> omitted = Stream.concat(plan.candidates().stream(),
                        plan.days().stream().flatMap(day -> day.places().stream()))
                .filter(place -> !included.contains(place.placeId()))
                .map(place -> new OmittedPlace(place.placeId(), place.name(), PlaceCategory.valueOf(place.category())))
                .toList();
        return new AiItineraryDetailResponse(row.aiItineraryId(), row.tripId(), row.baseItineraryId(), row.status(),
                row.title(), row.totalDays(), plan.totalDays(), row.totalDays() != plan.totalDays(), row.userPrompt(),
                row.summaryReason(), places.size(), days, omitted, atSeoul(row.savedAt()), atSeoul(row.createdAt()));
    }

    private static OffsetDateTime atSeoul(LocalDateTime time) {
        return time == null ? null : time.atZone(KST).toOffsetDateTime();
    }
}
