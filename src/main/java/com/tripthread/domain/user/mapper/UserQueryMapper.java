package com.tripthread.domain.user.mapper;

import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse.PlaceMode;
import com.tripthread.domain.user.dto.response.UserProfileResponse;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.domain.user.enums.UserRole;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserQueryMapper {

    boolean existsActiveUser(long userId);

    Optional<MyProfileRow> selectMyProfile(long userId);

    Optional<UserProfileResponse> selectProfile(long userId);

    long countUsers(@Param("nickname") String nickname, @Param("excludedId") Long excludedId);

    List<UserSummary> selectUsers(
            @Param("nickname") String nickname,
            @Param("excludedId") Long excludedId,
            @Param("offset") long offset,
            @Param("size") int size
    );

    List<PostRow> selectPosts(
            @Param("authorId") long authorId,
            @Param("viewerId") long viewerId,
            @Param("offset") long offset,
            @Param("size") int size
    );

    List<ImageRow> selectImages(@Param("postIds") List<Long> postIds);

    record MyProfileRow(
            long userId, String email, String nickname, String profileImageUrl, UserRole role,
            long postCount, long bookmarkedPlaceCount, LocalDateTime createdAt
    ) {
    }

    record PostRow(
            long postId, boolean aiGenerated, String content, PlaceMode placeMode, long likeCount,
            boolean liked, LocalDateTime createdAt, LocalDateTime updatedAt
    ) {
    }

    record ImageRow(
            long postId, long postImageId, String imageUrl, int sortOrder,
            long placeId, String name, PlaceCategory category
    ) {
    }
}
