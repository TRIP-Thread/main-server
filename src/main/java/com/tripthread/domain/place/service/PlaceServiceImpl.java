package com.tripthread.domain.place.service;

import com.tripthread.domain.feed.dto.response.CourseSummary;
import com.tripthread.domain.feed.service.PostCourseService;
import com.tripthread.domain.place.dto.PlaceItineraryContext;
import com.tripthread.domain.place.dto.PlaceSummary;
import com.tripthread.domain.place.dto.response.BookmarkedPlaceItem;
import com.tripthread.domain.place.dto.response.PlaceBookmarkResponse;
import com.tripthread.domain.place.dto.response.PlaceDetailResponse;
import com.tripthread.domain.place.dto.response.PlaceDetailResponse.PlaceAiSummary;
import com.tripthread.domain.place.dto.response.PlaceListItem;
import com.tripthread.domain.place.dto.response.PlacePostResponse;
import com.tripthread.domain.place.dto.response.PlacePostResponse.ImagePlace;
import com.tripthread.domain.place.dto.response.PlacePostResponse.PostAuthor;
import com.tripthread.domain.place.dto.response.PlacePostResponse.PostImage;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.mapper.PlaceMapper;
import com.tripthread.domain.place.mapper.PlaceMapper.DetailRow;
import com.tripthread.domain.place.mapper.PlaceMapper.Filter;
import com.tripthread.domain.place.mapper.PlaceMapper.ImageRow;
import com.tripthread.domain.place.mapper.PlaceMapper.PostRow;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.response.PageResponse;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PlaceServiceImpl implements PlaceService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PlaceMapper placeMapper;
    private final PostCourseService courses;

    @Override
    public Map<Long, PlaceSummary> getPlaceSummaries(List<Long> placeIds) {
        if (placeIds.isEmpty()) {
            return Map.of();
        }
        return placeMapper.selectPlaceSummaries(placeIds.stream().distinct().toList()).stream()
                .collect(Collectors.toUnmodifiableMap(PlaceSummary::placeId, Function.identity()));
    }

    @Override
    public Map<Long, PlaceItineraryContext> getPlaceItineraryContexts(List<Long> placeIds) {
        if (placeIds == null || placeIds.isEmpty()) {
            return Map.of();
        }
        return placeMapper.selectPlaceItineraryContexts(placeIds.stream().distinct().toList()).stream()
                .collect(Collectors.toUnmodifiableMap(PlaceItineraryContext::placeId, Function.identity()));
    }

    @Override
    public PageResponse<PlaceListItem> findPlaces(long userId, String keyword, String category, String region,
                                                  int page, int size) {
        long offset = pageOffset(page, size);
        Filter filter = new Filter(stripToNull(keyword), parseCategory(category), stripToNull(region));
        long total = placeMapper.countPlaces(filter);
        List<PlaceListItem> items = offset >= total
                ? List.of() : placeMapper.selectPlaces(userId, filter, offset, size);
        return PageResponse.of(items, page, size, total);
    }

    @Override
    public PlaceDetailResponse getPlace(long userId, long placeId) {
        DetailRow row = placeMapper.selectPlace(userId, placeId);
        if (row == null) {
            throw new BusinessException(ErrorCode.PLACE_NOT_FOUND);
        }
        PlaceAiSummary summary = row.summaryText() == null ? null : new PlaceAiSummary(
                row.summaryText(), row.summaryType(), row.generatedAt().atZone(KST).toOffsetDateTime()
        );
        return new PlaceDetailResponse(
                row.placeId(), row.name(), row.region(), row.category(), row.address(), row.latitude(),
                row.longitude(), row.thumbnailUrl(), row.description(), row.bookmarked(), summary
        );
    }

    @Override
    public PageResponse<PlacePostResponse> findPosts(long userId, long placeId, int page, int size) {
        long offset = pageOffset(page, size);
        requirePlace(placeId);
        long total = placeMapper.countPosts(placeId);
        if (offset >= total) {
            return PageResponse.of(List.of(), page, size, total);
        }

        List<PostRow> posts = placeMapper.selectPosts(userId, placeId, offset, size);
        if (posts.isEmpty()) {
            return PageResponse.of(List.of(), page, size, total);
        }

        List<Long> postIds = posts.stream().map(PostRow::postId).toList();
        Map<Long, List<ImageRow>> images = placeMapper.selectImages(postIds).stream()
                .collect(Collectors.groupingBy(ImageRow::postId));
        Map<Long, CourseSummary> summaries = courses.getSummaries(postIds);
        List<PlacePostResponse> items = posts.stream()
                .map(post -> toPost(userId, post, images.getOrDefault(post.postId(), List.of()),
                        summaries.get(post.postId())))
                .toList();
        return PageResponse.of(items, page, size, total);
    }

    @Override
    @Transactional
    public PlaceBookmarkResponse createBookmark(long userId, long placeId) {
        requirePlace(placeId);
        placeMapper.insertBookmark(userId, placeId);
        return new PlaceBookmarkResponse(placeId, true);
    }

    @Override
    @Transactional
    public PlaceBookmarkResponse deleteBookmark(long userId, long placeId) {
        requirePlace(placeId);
        placeMapper.deleteBookmark(userId, placeId);
        return new PlaceBookmarkResponse(placeId, false);
    }

    @Override
    public PageResponse<BookmarkedPlaceItem> findBookmarkedPlaces(long userId, int page, int size) {
        long offset = pageOffset(page, size);
        long total = placeMapper.countBookmarks(userId);
        if (offset >= total) {
            return PageResponse.of(List.of(), page, size, total);
        }

        List<BookmarkedPlaceItem> items = placeMapper.selectBookmarkedPlaces(userId, offset, size).stream()
                .map(row -> new BookmarkedPlaceItem(
                        row.placeId(), row.name(), row.region(), row.category(), row.address(), row.thumbnailUrl(),
                        row.bookmarkedAt().atZone(KST).toOffsetDateTime()))
                .toList();
        return PageResponse.of(items, page, size, total);
    }

    private void requirePlace(long placeId) {
        if (!placeMapper.existsPlace(placeId)) {
            throw new BusinessException(ErrorCode.PLACE_NOT_FOUND);
        }
    }

    private static PlacePostResponse toPost(long userId, PostRow post, List<ImageRow> rows,
            CourseSummary courseSummary) {
        PostAuthor author = post.aiGenerated() ? null
                : new PostAuthor(post.authorId(), post.nickname(), post.profileImageUrl());
        List<PostImage> images = rows.stream()
                .map(row -> new PostImage(row.postImageId(), row.imageUrl(), row.sortOrder(),
                        new ImagePlace(row.placeId(), row.name(), row.category())))
                .toList();
        return new PlacePostResponse(
                post.postId(), post.aiGenerated(), author, post.content(), post.placeMode(), images, courseSummary,
                post.likeCount(), post.liked(), author != null && author.userId() == userId,
                post.createdAt().atZone(KST).toOffsetDateTime(), post.updatedAt().atZone(KST).toOffsetDateTime()
        );
    }

    private static long pageOffset(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }
        return (long) page * size;
    }

    private static String stripToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static PlaceCategory parseCategory(String category) {
        if (category == null) {
            return null;
        }
        try {
            return PlaceCategory.valueOf(category);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PLACE_CATEGORY_INVALID);
        }
    }
}
