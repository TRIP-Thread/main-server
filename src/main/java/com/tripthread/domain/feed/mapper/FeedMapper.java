package com.tripthread.domain.feed.mapper;

import com.tripthread.domain.feed.enums.PostPlaceMode;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface FeedMapper {

    record PostRow(long postId, boolean aiGenerated, Long authorId, String nickname, String profileImageUrl,
                   String content, PostPlaceMode placeMode, long likeCount, boolean liked,
                   LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    record ImageRow(long postId, long postImageId, String imageUrl, int sortOrder, long placeId,
                    String name, PlaceCategory category, String address, String thumbnailUrl) {
    }

    record CourseCount(long postId, long dayCount, long placeCount) {
    }

    record CourseRow(int dayNumber, int visitOrder, long placeId, String name, PlaceCategory category) {
    }

    record ShareRow(long postId, boolean deleted, String authorNickname, String content,
                    String imageUrl, Long placeId) {
    }

    long countPosts();

    List<PostRow> selectPosts(@Param("userId") long userId, @Param("offset") long offset, @Param("size") int size);

    PostRow selectPost(@Param("userId") long userId, @Param("postId") long postId);

    List<ImageRow> selectImages(@Param("postIds") List<Long> postIds);

    List<CourseCount> selectCourseCounts(@Param("postIds") List<Long> postIds);

    List<CourseRow> selectCoursePlaces(long postId);

    List<ShareRow> selectShareRows(@Param("postIds") List<Long> postIds);
}
