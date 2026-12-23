package com.tripthread.domain.user.service;

import com.tripthread.domain.feed.dto.response.CourseSummary;
import com.tripthread.domain.feed.service.PostCourseService;
import com.tripthread.domain.user.dto.response.MyProfileResponse;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse.ImagePlace;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse.PostImage;
import com.tripthread.domain.user.dto.response.UserProfileResponse;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.domain.user.mapper.UserQueryMapper;
import com.tripthread.domain.user.mapper.UserQueryMapper.ImageRow;
import com.tripthread.domain.user.mapper.UserQueryMapper.MyProfileRow;
import com.tripthread.domain.user.mapper.UserQueryMapper.PostRow;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.response.PageResponse;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class UserQueryServiceImpl implements UserQueryService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_NICKNAME_LENGTH = 50;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final UserQueryMapper queryMapper;
    private final PostCourseService courses;

    @Override
    public MyProfileResponse getMyProfile(long viewerId) {
        MyProfileRow row = queryMapper.selectMyProfile(viewerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMON_UNAUTHORIZED));
        return new MyProfileResponse(
                row.userId(), row.email(), row.nickname(), row.profileImageUrl(), row.role(),
                row.postCount(), row.bookmarkedPlaceCount(), row.createdAt().atZone(KST).toOffsetDateTime()
        );
    }

    @Override
    public PageResponse<UserSummary> findUsers(long viewerId, String nickname, boolean excludeMe, int page, int size) {
        requireActiveViewer(viewerId);
        long offset = validatedOffset(page, size);
        if (nickname.codePointCount(0, nickname.length()) > MAX_NICKNAME_LENGTH) {
            return PageResponse.of(List.of(), page, size, 0);
        }

        String escaped = nickname.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        Long excludedId = excludeMe ? viewerId : null;
        long total = queryMapper.countUsers(escaped, excludedId);
        List<UserSummary> items = offset >= total ? List.of()
                : queryMapper.selectUsers(escaped, excludedId, offset, size);
        return PageResponse.of(items, page, size, total);
    }

    @Override
    public UserProfileResponse getProfile(long viewerId, long userId) {
        boolean isSelf = viewerId == userId;
        if (!isSelf) {
            requireActiveViewer(viewerId);
        }
        return requireProfile(userId, isSelf ? ErrorCode.COMMON_UNAUTHORIZED : ErrorCode.USER_NOT_FOUND);
    }

    @Override
    public PageResponse<UserPostSummaryResponse> findPosts(long viewerId, long userId, int page, int size) {
        UserProfileResponse profile;
        long offset;
        if (viewerId == userId) {
            profile = requireProfile(userId, ErrorCode.COMMON_UNAUTHORIZED);
            offset = validatedOffset(page, size);
        } else {
            requireActiveViewer(viewerId);
            offset = validatedOffset(page, size);
            profile = requireProfile(userId, ErrorCode.USER_NOT_FOUND);
        }
        if (offset >= profile.postCount()) {
            return PageResponse.of(List.of(), page, size, profile.postCount());
        }

        List<PostRow> posts = queryMapper.selectPosts(userId, viewerId, offset, size);
        Map<Long, List<PostImage>> images = imagesByPost(posts);
        UserSummary author = profile.toSummary();
        Map<Long, CourseSummary> summaries = courses.getSummaries(posts.stream().map(PostRow::postId).toList());
        List<UserPostSummaryResponse> items = posts.stream()
                .map(post -> new UserPostSummaryResponse(
                        post.postId(), post.aiGenerated(), author, post.content(), post.placeMode(),
                        images.getOrDefault(post.postId(), List.of()), summaries.get(post.postId()),
                        post.likeCount(), post.liked(),
                        viewerId == userId, post.createdAt().atZone(KST).toOffsetDateTime(),
                        post.updatedAt().atZone(KST).toOffsetDateTime()
                ))
                .toList();
        return PageResponse.of(items, page, size, profile.postCount());
    }

    private static long validatedOffset(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }
        return (long) page * size;
    }

    private void requireActiveViewer(long viewerId) {
        if (!queryMapper.existsActiveUser(viewerId)) {
            throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
        }
    }

    private UserProfileResponse requireProfile(long userId, ErrorCode missingProfileCode) {
        return queryMapper.selectProfile(userId).orElseThrow(() -> new BusinessException(missingProfileCode));
    }

    private Map<Long, List<PostImage>> imagesByPost(List<PostRow> posts) {
        if (posts.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = posts.stream().map(PostRow::postId).toList();
        return queryMapper.selectImages(ids).stream()
                .collect(Collectors.groupingBy(ImageRow::postId,
                        Collectors.mapping(UserQueryServiceImpl::toPostImage, Collectors.toList())));
    }

    private static PostImage toPostImage(ImageRow row) {
        ImagePlace place = new ImagePlace(row.placeId(), row.name(), row.category());
        return new PostImage(row.postImageId(), row.imageUrl(), row.sortOrder(), place);
    }
}
