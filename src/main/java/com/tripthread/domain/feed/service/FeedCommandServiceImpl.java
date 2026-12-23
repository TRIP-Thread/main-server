package com.tripthread.domain.feed.service;

import com.tripthread.domain.feed.dto.request.CreatePostRequest;
import com.tripthread.domain.feed.dto.request.PostCourseRequest;
import com.tripthread.domain.feed.dto.response.PostDetailResponse;
import com.tripthread.domain.feed.dto.response.PostLikeResponse;
import com.tripthread.domain.feed.enums.PostPlaceMode;
import com.tripthread.domain.feed.mapper.FeedCommandMapper;
import com.tripthread.domain.feed.mapper.FeedCommandMapper.LockedPost;
import com.tripthread.domain.feed.mapper.FeedCommandMapper.NewCoursePlace;
import com.tripthread.domain.feed.mapper.FeedCommandMapper.NewImage;
import com.tripthread.domain.feed.mapper.FeedCommandMapper.NewPost;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.plan.dto.DayPlaces;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.service.UserService;
import com.tripthread.domain.user.service.UserSummaryService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.storage.FileStorageService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Service
@RequiredArgsConstructor
public class FeedCommandServiceImpl implements FeedCommandService {

    private static final int MAX_IMAGES = 5;
    private static final int MAX_CONTENT_LENGTH = 1000;

    private final FeedCommandMapper mapper;
    private final FeedService feed;
    private final PlaceService places;
    private final PlanService plans;
    private final TripService trips;
    private final UserSummaryService summaries;
    private final UserService users;
    private final FileStorageService storage;
    private final PlatformTransactionManager transactionManager;

    @Override
    public PostDetailResponse createPost(long userId, CreatePostRequest request, List<MultipartFile> images) {
        validateContent(request.content());
        if (images == null || images.isEmpty() || images.size() > MAX_IMAGES) {
            throw new BusinessException(ErrorCode.FEED_IMAGE_COUNT_INVALID);
        }
        List<Long> placeIds = mapPlaces(request.placeMode(), request.placeIds(), images.size());
        PostCourseRequest course = request.course();
        if (course != null) {
            course.validate();
        }
        var upload = new PostUpload();
        try {
            var outside = new TransactionTemplate(transactionManager);
            outside.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);
            outside.executeWithoutResult(status -> {
                requireActiveAuthor(userId);
                if (!places.getPlaceSummaries(placeIds).keySet().containsAll(placeIds)) {
                    throw new BusinessException(ErrorCode.PLACE_NOT_FOUND);
                }
                for (int i = 0; i < images.size(); i++) {
                    upload.store(placeIds.get(i), images.get(i));
                }
            });

            var write = new TransactionTemplate(transactionManager);
            write.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            return write.execute(status -> {
                // 탈퇴와 동일하게 방을 먼저 잠근다. 작성자 확인 후 PLAN이 멤버십과 버전을 검증한다.
                if (course != null && !trips.lockActiveTrip(course.tripId())) {
                    throw new BusinessException(ErrorCode.TRIP_NOT_FOUND);
                }
                lockActiveUser(userId);
                List<NewCoursePlace> stops = course == null ? List.of() : selectCourse(course, userId);
                var post = new NewPost(userId, request.content(), request.placeMode());
                if (mapper.insertPost(post) != 1 || post.getId() == null
                        || mapper.insertImages(post.getId(), upload.images) != images.size()) {
                    throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
                }
                if (!stops.isEmpty() && mapper.insertCoursePlaces(post.getId(), stops) != stops.size()) {
                    throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
                }
                PostDetailResponse detail = feed.getPost(userId, post.getId());
                upload.postId = post.getId();
                if (TransactionSynchronizationManager.isSynchronizationActive()) {
                    TransactionSynchronizationManager.registerSynchronization(upload);
                }
                return detail;
            });
        } catch (RuntimeException | Error ex) {
            upload.cleanupAfterFailure();
            if (ex instanceof DataAccessException || ex instanceof TransactionException) {
                var failure = new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
                failure.initCause(ex);
                throw failure;
            }
            throw ex;
        }
    }

    @Override
    @Transactional
    public PostDetailResponse updatePost(long userId, long postId, String content) {
        validateContent(content);
        requireOwner(userId, postId);
        mapper.updateContent(postId, content);
        return feed.getPost(userId, postId);
    }

    @Override
    @Transactional
    public void deletePost(long userId, long postId) {
        requireOwner(userId, postId);
        if (mapper.softDeletePost(postId) != 1) {
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
        }
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PostLikeResponse likePost(long userId, long postId) {
        lockLikeTarget(userId, postId);
        mapper.insertLike(userId, postId);
        return new PostLikeResponse(postId, true, mapper.countLikes(postId));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PostLikeResponse unlikePost(long userId, long postId) {
        lockLikeTarget(userId, postId);
        mapper.deleteLike(userId, postId);
        return new PostLikeResponse(postId, false, mapper.countLikes(postId));
    }

    private List<NewCoursePlace> selectCourse(PostCourseRequest course, long userId) {
        List<DayPlaces> plan = plans.getPlanForPostCourse(course.tripId(), userId, course.expectedVersion());
        List<NewCoursePlace> stops = new ArrayList<>();
        // 원본을 한 방향으로만 진행해 DAY와 장소 제외만 허용한다.
        int index = 0;
        for (var selected : course.days()) {
            while (index < plan.size() && plan.get(index).dayNumber() < selected.dayNumber()) {
                index++;
            }
            if (index == plan.size() || plan.get(index).dayNumber() != selected.dayNumber()) {
                throw new BusinessException(ErrorCode.FEED_COURSE_INVALID);
            }
            int matched = 0;
            for (long placeId : plan.get(index).placeIds()) {
                if (placeId == selected.placeIds().get(matched)) {
                    matched++;
                    stops.add(new NewCoursePlace(selected.dayNumber(), matched, placeId));
                    if (matched == selected.placeIds().size()) {
                        break;
                    }
                }
            }
            if (matched != selected.placeIds().size()) {
                throw new BusinessException(ErrorCode.FEED_COURSE_INVALID);
            }
            index++;
        }
        return stops;
    }

    private void requireActiveAuthor(long userId) {
        try {
            summaries.getActiveSummary(userId);
        } catch (BusinessException ex) {
            if (ex.getErrorCode() == ErrorCode.USER_NOT_FOUND) {
                throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
            }
            throw ex;
        }
    }

    private void lockActiveUser(long userId) {
        users.lockAuthAccountById(userId)
                .filter(account -> !account.withdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMON_UNAUTHORIZED));
    }

    private void requireOwner(long userId, long postId) {
        LockedPost post = lockPost(userId, postId);
        if (post.aiGenerated() || post.authorId() == null || post.authorId() != userId) {
            throw new BusinessException(ErrorCode.FEED_FORBIDDEN);
        }
    }

    private void lockLikeTarget(long userId, long postId) {
        LockedPost post = lockPost(userId, postId);
        if (!post.aiGenerated() && post.authorId() == null) {
            throw new BusinessException(ErrorCode.FEED_POST_NOT_FOUND);
        }
    }

    private LockedPost lockPost(long userId, long postId) {
        // 탈퇴와 같은 순서로 요청자와 게시물을 잠근다. 탈퇴한 요청자에게는 게시물 상태를 노출하지 않는다.
        lockActiveUser(userId);
        LockedPost post = mapper.selectPostForUpdate(postId);
        if (post == null) {
            throw new BusinessException(ErrorCode.FEED_POST_NOT_FOUND);
        }
        return post;
    }

    private static void validateContent(String content) {
        if (content == null || content.isBlank() || content.codePointCount(0, content.length()) > MAX_CONTENT_LENGTH) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }
    }

    private static List<Long> mapPlaces(PostPlaceMode mode, List<Long> ids, int count) {
        if (mode == null || ids == null || ids.isEmpty() || ids.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ErrorCode.FEED_PLACE_MAPPING_REQUIRED);
        }
        if (mode == PostPlaceMode.SINGLE && ids.size() == 1) {
            return Collections.nCopies(count, ids.getFirst());
        }
        if (ids.size() != count || (mode == PostPlaceMode.SINGLE && !ids.stream().allMatch(ids.getFirst()::equals))) {
            throw new BusinessException(ErrorCode.FEED_PLACE_MAPPING_REQUIRED);
        }
        return List.copyOf(ids);
    }

    // 외부 트랜잭션의 최종 결과까지 추적하고, 예외와 롤백이 겹쳐도 요청별 파일을 한 번만 정리한다.
    private final class PostUpload implements TransactionSynchronization {
        private final List<NewImage> images = new ArrayList<>();
        private Long postId;

        private void store(long placeId, MultipartFile file) {
            images.add(new NewImage(placeId, storage.storeImage(file, "posts")));
        }

        @Override
        public void afterCompletion(int status) {
            if (status == STATUS_ROLLED_BACK) {
                discard();
            } else if (status == STATUS_COMMITTED) {
                images.clear();
            } else {
                cleanupAfterFailure();
            }
        }

        private void cleanupAfterFailure() {
            if (images.isEmpty()) {
                return;
            }
            // 저장 작업을 마친 뒤 발생한 예외는 커밋 응답 유실일 수 있다.
            if (postId != null && !confirmedAbsent()) {
                images.clear();
                return;
            }
            discard();
        }

        private boolean confirmedAbsent() {
            var check = new TransactionTemplate(transactionManager);
            check.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            try {
                return Boolean.TRUE.equals(check.execute(status -> mapper.selectStoredPostId(postId) == null));
            } catch (RuntimeException ex) {
                log.warn("게시물 커밋 결과 확인 실패로 이미지 보존, postId={}", postId, ex);
                return false;
            }
        }

        private void discard() {
            while (!images.isEmpty()) {
                NewImage image = images.removeLast();
                try {
                    storage.deleteQuietly(image.imageUrl());
                } catch (RuntimeException ex) {
                    log.warn("게시물 이미지 보상 삭제 실패", ex);
                }
            }
        }
    }
}
