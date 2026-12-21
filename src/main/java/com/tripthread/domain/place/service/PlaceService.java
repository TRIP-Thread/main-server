package com.tripthread.domain.place.service;

import com.tripthread.domain.place.dto.response.BookmarkedPlaceItem;
import com.tripthread.domain.place.dto.response.PlaceBookmarkResponse;
import com.tripthread.domain.place.dto.response.PlaceDetailResponse;
import com.tripthread.domain.place.dto.response.PlaceListItem;
import com.tripthread.domain.place.dto.response.PlacePostResponse;
import com.tripthread.global.response.PageResponse;

public interface PlaceService {

    PageResponse<PlaceListItem> findPlaces(long userId, String keyword, String category, String region,
                                           int page, int size);

    PlaceDetailResponse getPlace(long userId, long placeId);

    PageResponse<PlacePostResponse> findPosts(long userId, long placeId, int page, int size);

    PlaceBookmarkResponse createBookmark(long userId, long placeId);

    PlaceBookmarkResponse deleteBookmark(long userId, long placeId);

    PageResponse<BookmarkedPlaceItem> findBookmarkedPlaces(long userId, int page, int size);
}
