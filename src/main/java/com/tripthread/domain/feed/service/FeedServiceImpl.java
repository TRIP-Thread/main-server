package com.tripthread.domain.feed.service;

import com.tripthread.domain.feed.dto.PostShareData;
import com.tripthread.domain.feed.dto.response.PostDetailResponse;
import com.tripthread.domain.feed.dto.response.PostDetailResponse.DetailImage;
import com.tripthread.domain.feed.dto.response.PostDetailResponse.DetailPlace;
import com.tripthread.domain.feed.dto.response.PostSummaryResponse;
import com.tripthread.domain.feed.dto.response.PostSummaryResponse.SummaryImage;
import com.tripthread.domain.feed.dto.response.PostSummaryResponse.SummaryPlace;
import com.tripthread.domain.feed.mapper.FeedMapper;
import com.tripthread.domain.feed.mapper.FeedMapper.ImageRow;
import com.tripthread.domain.feed.mapper.FeedMapper.PostRow;
import com.tripthread.domain.feed.mapper.FeedMapper.ShareRow;
import com.tripthread.domain.place.dto.PlaceSummary;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.response.PageResponse;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class FeedServiceImpl implements FeedService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final FeedMapper mapper;
    private final PlaceService placeService;

    @Override
    public PageResponse<PostSummaryResponse> findPosts(long userId, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }
        long offset = (long) page * size;
        long total = mapper.countPosts();
        if (offset >= total) {
            return PageResponse.of(List.of(), page, size, total);
        }

        List<PostRow> posts = mapper.selectPosts(userId, offset, size);
        if (posts.isEmpty()) {
            return PageResponse.of(List.of(), page, size, total);
        }

        List<Long> ids = posts.stream().map(PostRow::postId).toList();
        Map<Long, List<ImageRow>> images = mapper.selectImages(ids).stream()
                .collect(Collectors.groupingBy(ImageRow::postId));
        List<PostSummaryResponse> items = posts.stream()
                .map(post -> toSummary(userId, post, images.getOrDefault(post.postId(), List.of())))
                .toList();
        return PageResponse.of(items, page, size, total);
    }

    @Override
    public PostDetailResponse getPost(long userId, long postId) {
        PostRow post = mapper.selectPost(userId, postId);
        if (post == null) {
            throw new BusinessException(ErrorCode.FEED_POST_NOT_FOUND);
        }
        List<DetailImage> images = mapper.selectImages(List.of(postId)).stream()
                .map(row -> new DetailImage(row.postImageId(), row.imageUrl(), row.sortOrder(),
                        new DetailPlace(row.placeId(), row.name(), row.category(), row.address(), row.thumbnailUrl())))
                .toList();
        UserSummary author = authorOf(post);
        return new PostDetailResponse(
                postId, post.aiGenerated(), author, post.content(), post.placeMode(), images,
                post.likeCount(), post.liked(), author != null && author.userId() == userId,
                post.createdAt().atZone(KST).toOffsetDateTime(), post.updatedAt().atZone(KST).toOffsetDateTime()
        );
    }

    private static PostSummaryResponse toSummary(long userId, PostRow post, List<ImageRow> rows) {
        List<SummaryImage> images = rows.stream()
                .map(row -> new SummaryImage(row.postImageId(), row.imageUrl(), row.sortOrder(),
                        new SummaryPlace(row.placeId(), row.name(), row.category())))
                .toList();
        UserSummary author = authorOf(post);
        return new PostSummaryResponse(
                post.postId(), post.aiGenerated(), author, post.content(), post.placeMode(), images,
                post.likeCount(), post.liked(), author != null && author.userId() == userId,
                post.createdAt().atZone(KST).toOffsetDateTime(), post.updatedAt().atZone(KST).toOffsetDateTime()
        );
    }

    private static UserSummary authorOf(PostRow post) {
        return post.aiGenerated() ? null : new UserSummary(post.authorId(), post.nickname(), post.profileImageUrl());
    }

    @Override
    public @Nullable PostShareData getPostShareData(Long postId) {
        return getPostShareDataByIds(List.of(postId)).get(postId);
    }

    @Override
    public Map<Long, PostShareData> getPostShareDataByIds(List<Long> postIds) {
        if (postIds.isEmpty()) {
            return Map.of();
        }
        List<ShareRow> rows = mapper.selectShareRows(postIds.stream().distinct().toList());
        List<Long> placeIds = rows.stream().map(ShareRow::placeId).filter(Objects::nonNull).distinct().toList();
        Map<Long, PlaceSummary> places = placeIds.isEmpty() ? Map.of() : placeService.getPlaceSummaries(placeIds);
        if (!places.keySet().containsAll(placeIds)) {
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR, "게시물 이미지에 연결된 장소 누락");
        }
        Map<Long, List<ShareRow>> byPost = rows.stream().collect(Collectors.groupingBy(ShareRow::postId));
        return byPost.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> toShareData(entry.getValue(), places)));
    }

    private static PostShareData toShareData(List<ShareRow> rows, Map<Long, PlaceSummary> places) {
        ShareRow first = rows.getFirst();
        if (first.deleted()) {
            return new PostShareData(first.postId(), true, null, null, null, List.of());
        }
        List<PlaceSummary> ordered = rows.stream()
                .map(ShareRow::placeId).filter(Objects::nonNull).distinct().map(places::get).toList();
        return new PostShareData(
                first.postId(), false, first.authorNickname(), first.content(), first.imageUrl(), ordered
        );
    }
}
