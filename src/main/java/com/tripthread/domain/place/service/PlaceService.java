package com.tripthread.domain.place.service;

import com.tripthread.domain.place.dto.PlaceItineraryContext;
import com.tripthread.domain.place.dto.PlaceSummary;
import com.tripthread.domain.place.dto.response.BookmarkedPlaceItem;
import com.tripthread.domain.place.dto.response.PlaceBookmarkResponse;
import com.tripthread.domain.place.dto.response.PlaceDetailResponse;
import com.tripthread.domain.place.dto.response.PlaceListItem;
import com.tripthread.domain.place.dto.response.PlacePostResponse;
import com.tripthread.global.response.PageResponse;
import java.util.List;
import java.util.Map;

public interface PlaceService {

    /** 중복 ID는 한 번만 조회하고 존재하지 않는 ID는 결과에서 제외한다. */
    Map<Long, PlaceSummary> getPlaceSummaries(List<Long> placeIds);

    /** AI 일정 추천용 장소 설명 및 AI 분위기 요약 컨텍스트를 배치 조회한다. */
    default Map<Long, PlaceItineraryContext> getPlaceItineraryContexts(List<Long> placeIds) {
        return Map.of();
    }

    PageResponse<PlaceListItem> findPlaces(long userId, String keyword, String category, String region,
                                           int page, int size);

    PlaceDetailResponse getPlace(long userId, long placeId);

    PageResponse<PlacePostResponse> findPosts(long userId, long placeId, int page, int size);

    PlaceBookmarkResponse createBookmark(long userId, long placeId);

    PlaceBookmarkResponse deleteBookmark(long userId, long placeId);

    PageResponse<BookmarkedPlaceItem> findBookmarkedPlaces(long userId, int page, int size);
}
