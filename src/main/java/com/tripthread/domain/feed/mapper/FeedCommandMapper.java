package com.tripthread.domain.feed.mapper;

import com.tripthread.domain.feed.enums.PostPlaceMode;
import java.util.List;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface FeedCommandMapper {

    @Getter
    @RequiredArgsConstructor
    class NewPost {
        @Setter private Long id;
        private final long authorId;
        private final String content;
        private final PostPlaceMode placeMode;
    }

    record NewImage(long placeId, String imageUrl) {
    }

    record NewCoursePlace(int dayNumber, int visitOrder, long placeId) {
    }

    record LockedPost(Long authorId, boolean aiGenerated) {
    }

    int insertPost(NewPost post);

    int insertImages(@Param("postId") long postId, @Param("images") List<NewImage> images);

    int insertCoursePlaces(@Param("postId") long postId, @Param("places") List<NewCoursePlace> places);

    Long selectStoredPostId(long postId);

    LockedPost selectPostForUpdate(long postId);

    void updateContent(@Param("postId") long postId, @Param("content") String content);

    int softDeletePost(long postId);

    void insertLike(@Param("userId") long userId, @Param("postId") long postId);

    void deleteLike(@Param("userId") long userId, @Param("postId") long postId);

    long countLikes(long postId);
}
