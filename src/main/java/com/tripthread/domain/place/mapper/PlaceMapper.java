package com.tripthread.domain.place.mapper;

import com.tripthread.domain.place.dto.PlaceItineraryContext;
import com.tripthread.domain.place.dto.PlaceSummary;
import com.tripthread.domain.place.dto.response.PlaceListItem;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PlaceMapper {

    record Filter(String keyword, PlaceCategory category, String region) {
    }

    record DetailRow(long placeId, String name, String region, PlaceCategory category, String address,
                     BigDecimal latitude, BigDecimal longitude, String thumbnailUrl, boolean bookmarked,
                     String description, String summaryText, String summaryType, LocalDateTime generatedAt) {
    }

    record PostRow(long postId, boolean aiGenerated, Long authorId, String nickname, String profileImageUrl,
                   String content, String placeMode, long likeCount, boolean liked,
                   LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    record ImageRow(long postId, long postImageId, String imageUrl, int sortOrder,
                    long placeId, String name, PlaceCategory category) {
    }

    record BookmarkRow(long placeId, String name, String region, PlaceCategory category, String address,
                       String thumbnailUrl, LocalDateTime bookmarkedAt) {
    }

    long countPlaces(@Param("filter") Filter filter);

    List<PlaceListItem> selectPlaces(@Param("userId") long userId, @Param("filter") Filter filter,
                                     @Param("offset") long offset, @Param("size") int size);

    DetailRow selectPlace(@Param("userId") long userId, @Param("placeId") long placeId);

    List<PlaceSummary> selectPlaceSummaries(@Param("placeIds") List<Long> placeIds);

    List<PlaceItineraryContext> selectPlaceItineraryContexts(@Param("placeIds") List<Long> placeIds);

    boolean existsPlace(@Param("placeId") long placeId);

    long countPosts(@Param("placeId") long placeId);

    List<PostRow> selectPosts(@Param("userId") long userId, @Param("placeId") long placeId,
                              @Param("offset") long offset, @Param("size") int size);

    List<ImageRow> selectImages(@Param("postIds") List<Long> postIds);

    int insertBookmark(@Param("userId") long userId, @Param("placeId") long placeId);

    int deleteBookmark(@Param("userId") long userId, @Param("placeId") long placeId);

    long countBookmarks(@Param("userId") long userId);

    List<BookmarkRow> selectBookmarkedPlaces(@Param("userId") long userId,
                                            @Param("offset") long offset, @Param("size") int size);
}
