package com.tripthread.domain.feed.service;

import static com.tripthread.domain.feed.enums.PostPlaceMode.MULTI;
import static com.tripthread.domain.feed.enums.PostPlaceMode.SINGLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.feed.dto.request.CreatePostRequest;
import com.tripthread.domain.feed.dto.request.PostCourseRequest;
import com.tripthread.domain.feed.dto.request.PostCourseRequest.CourseDayRequest;
import com.tripthread.domain.feed.dto.response.PostLikeResponse;
import com.tripthread.domain.feed.mapper.FeedCommandMapper;
import com.tripthread.domain.feed.mapper.FeedCommandMapper.LockedPost;
import com.tripthread.domain.feed.mapper.FeedCommandMapper.NewImage;
import com.tripthread.domain.feed.mapper.FeedCommandMapper.NewPost;
import com.tripthread.domain.place.dto.PlaceSummary;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.plan.dto.DayPlaces;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.service.UserService;
import com.tripthread.domain.user.service.UserSummaryService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.storage.FileStorageService;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
class FeedCommandServiceImplTest {

    private static final CreatePostRequest SINGLE_PLACE = new CreatePostRequest("제주", SINGLE, List.of(12L));

    @Mock private FeedCommandMapper mapper;
    @Mock private FeedService feed;
    @Mock private PlaceService places;
    @Mock private PlanService plans;
    @Mock private TripService trips;
    @Mock private UserSummaryService summaries;
    @Mock private UserService users;
    @Mock private FileStorageService storage;
    @Mock private PlatformTransactionManager transactions;
    @Mock private MultipartFile first;
    @Mock private MultipartFile second;
    @InjectMocks private FeedCommandServiceImpl service;

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "\n\t"})
    void rejectsMissingAndBlankContent(String content) {
        assertInvalidContent(content);
    }

    @Test
    void rejectsOverlongContentBeforeWriting() {
        assertInvalidContent("가".repeat(1001));
    }

    private void assertInvalidContent(String content) {
        var request = new CreatePostRequest(content, SINGLE, List.of(12L));
        assertError(() -> service.createPost(7, request, List.of(first)), ErrorCode.COMMON_INVALID_INPUT);
        assertError(() -> service.updatePost(7, 55, content), ErrorCode.COMMON_INVALID_INPUT);
        verifyNoInteractions(storage, mapper, transactions);
    }

    @Test
    void rejectsInvalidMappingsBeforeAnyIo() {
        for (var request : List.of(
                new CreatePostRequest("글", null, List.of(12L)),
                new CreatePostRequest("글", SINGLE, null),
                new CreatePostRequest("글", SINGLE, List.of()),
                new CreatePostRequest("글", SINGLE, List.of(12L, 13L)),
                new CreatePostRequest("글", SINGLE, List.of(12L, 12L, 12L)),
                new CreatePostRequest("글", SINGLE, Arrays.asList(null, null)),
                new CreatePostRequest("글", MULTI, List.of(12L)),
                new CreatePostRequest("글", MULTI, Arrays.asList(12L, null)))) {
            assertError(() -> service.createPost(7, request, List.of(first, second)),
                    ErrorCode.FEED_PLACE_MAPPING_REQUIRED);
        }
        verifyNoInteractions(storage, places, summaries, users, mapper, transactions);
    }

    @Test
    void missingPlaceOrInactiveAuthorPreventsUpload() {
        var request = new CreatePostRequest("글", MULTI, List.of(12L, 13L));
        when(places.getPlaceSummaries(anyList())).thenReturn(Map.of(12L, mock(PlaceSummary.class)));
        assertError(() -> service.createPost(7, request, List.of(first, second)), ErrorCode.PLACE_NOT_FOUND);
        when(summaries.getActiveSummary(7L)).thenThrow(new BusinessException(ErrorCode.USER_NOT_FOUND));
        assertError(() -> service.createPost(7, SINGLE_PLACE, List.of(first)), ErrorCode.COMMON_UNAUTHORIZED);
        verifyNoInteractions(storage, users, mapper);
    }

    @Test
    void storesAfterValidationAndBeforeLockThenKeepsBothImagesInOrder() {
        prepareUpload();
        prepareInsert();
        when(mapper.insertImages(eq(55L), anyList())).thenReturn(2);
        service.createPost(7, new CreatePostRequest("글", SINGLE, List.of(12L, 12L)), List.of(first, second));

        var order = inOrder(summaries, places, storage, users, mapper, feed);
        order.verify(summaries).getActiveSummary(7L);
        order.verify(places).getPlaceSummaries(List.of(12L, 12L));
        order.verify(storage).storeImage(first, "posts");
        order.verify(storage).storeImage(second, "posts");
        order.verify(users).lockAuthAccountById(7);
        order.verify(mapper).insertPost(any());
        order.verify(mapper).insertImages(55, List.of(new NewImage(12, "a"), new NewImage(12, "b")));
        order.verify(feed).getPost(7, 55);
        order.verifyNoMoreInteractions();
    }

    @Test
    void mapsOneCommonPlaceOrIndividualPlacesInUploadOrder() {
        prepareUpload();
        prepareInsert();
        when(mapper.insertImages(eq(55L), anyList())).thenReturn(2);
        upload();
        verify(mapper).insertImages(55, List.of(new NewImage(12, "a"), new NewImage(12, "b")));
        when(places.getPlaceSummaries(List.of(13L, 12L)))
                .thenReturn(Map.of(12L, mock(PlaceSummary.class), 13L, mock(PlaceSummary.class)));
        service.createPost(7, new CreatePostRequest("글", MULTI, List.of(13L, 12L)), List.of(first, second));
        verify(mapper).insertImages(55, List.of(new NewImage(13, "a"), new NewImage(12, "b")));
    }

    @Test
    void cleansPartialUploadWhenNextFileFails() {
        when(places.getPlaceSummaries(anyList())).thenReturn(Map.of(12L, mock(PlaceSummary.class)));
        when(storage.storeImage(first, "posts")).thenReturn("a");
        when(storage.storeImage(second, "posts")).thenThrow(new BusinessException(ErrorCode.FILE_STORAGE_FAILED));
        assertError(this::upload, ErrorCode.FILE_STORAGE_FAILED);
        verify(storage).deleteQuietly("a");
        verifyNoInteractions(users, mapper);
    }

    @Test
    void cleansBothImagesWhenUserDisappearsAfterUpload() {
        prepareUpload();
        assertError(this::upload, ErrorCode.COMMON_UNAUTHORIZED);
        verifyCleanup();
        verifyNoInteractions(mapper);
    }

    @Test
    void cleanupFailureDoesNotMaskWithdrawalOrPreventOtherDeletes() {
        prepareUpload();
        var withdrawn = mock(UserAuthAccount.class);
        when(withdrawn.withdrawn()).thenReturn(true);
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(withdrawn));
        doThrow(new IllegalStateException("cleanup failure")).when(storage).deleteQuietly("b");
        assertError(this::upload, ErrorCode.COMMON_UNAUTHORIZED);
        verifyCleanup();
        verifyNoInteractions(mapper);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void failedInsertOrMissingGeneratedIdCleansBothFiles(int rows) {
        prepareUpload();
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(mock(UserAuthAccount.class)));
        when(mapper.insertPost(any())).thenReturn(rows);
        assertError(this::upload, ErrorCode.COMMON_INTERNAL_ERROR);
        verifyCleanup();
        verifyNoInteractions(feed);
    }

    @Test
    void partialImageInsertRollsBackAndCleansBothFiles() {
        prepareUpload();
        prepareInsert();
        when(mapper.insertImages(eq(55L), anyList())).thenReturn(1);
        assertError(this::upload, ErrorCode.COMMON_INTERNAL_ERROR);
        verify(transactions).rollback(any());
        verifyCleanup();
        verifyNoInteractions(feed);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void cleansBothFilesOnConfirmedFailureAndPreservesTransactionCause(boolean commit) {
        var write = new SimpleTransactionStatus();
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus(), write);
        prepareUpload();
        prepareInsert();
        var failure = new TransactionSystemException("database failure");
        if (commit) {
            when(mapper.insertImages(eq(55L), anyList())).thenReturn(2);
            when(mapper.selectStoredPostId(55)).thenReturn(null);
            doNothing().doThrow(failure).doNothing().when(transactions).commit(any());
        } else {
            doThrow(failure).when(transactions).rollback(write);
        }
        assertDatabaseFailure(failure);
        verifyCleanup();
    }

    @Test
    void translatesImageInsertFailureAndSkipsCommitCheck() {
        prepareUpload();
        prepareInsert();
        var failure = new DataIntegrityViolationException("failed insert");
        when(mapper.insertImages(eq(55L), anyList())).thenThrow(failure);
        assertDatabaseFailure(failure);
        verifyCleanup();
        verify(mapper, never()).selectStoredPostId(55);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void unknownCompletionAndCatchKeepFilesWhenPostExistsOrCheckFails(boolean exists) {
        prepareUpload();
        prepareInsert();
        when(mapper.insertImages(eq(55L), anyList())).thenReturn(2);
        if (exists) {
            when(mapper.selectStoredPostId(55)).thenReturn(55L);
        } else {
            when(mapper.selectStoredPostId(55)).thenThrow(new DataAccessResourceFailureException("offline"));
        }
        var failure = new TransactionSystemException("commit reply lost");
        doNothing().doAnswer(call -> {
            TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_UNKNOWN);
            throw failure;
        }).doNothing().when(transactions).commit(any());
        TransactionSynchronizationManager.initSynchronization();
        try {
            assertDatabaseFailure(failure);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        verify(transactions).getTransaction(argThat(definition ->
                definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW));
        verify(mapper).selectStoredPostId(55);
        verify(storage, never()).deleteQuietly(any());
    }

    private void assertDatabaseFailure(RuntimeException cause) {
        assertThatThrownBy(this::upload).hasCause(cause).isInstanceOfSatisfying(BusinessException.class, ex -> {
            assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_INTERNAL_ERROR);
            assertThat(ex.getMessage()).isEqualTo(ErrorCode.COMMON_INTERNAL_ERROR.getMessage());
        });
    }

    @Test
    void otherAuthorAiAndNullAuthorCannotBeChanged() {
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(mock(UserAuthAccount.class)));
        for (var post : List.of(new LockedPost(8L, false), new LockedPost(null, false),
                new LockedPost(null, true), new LockedPost(7L, true))) {
            when(mapper.selectPostForUpdate(55)).thenReturn(post);
            assertError(() -> service.updatePost(7, 55, "수정"), ErrorCode.FEED_FORBIDDEN);
            assertError(() -> service.deletePost(7, 55), ErrorCode.FEED_FORBIDDEN);
        }
        verifyNoInteractions(feed, storage);
    }

    @Test
    void checksCallerBeforePostVisibilityOnEveryMutation() {
        assertMutationErrors(ErrorCode.COMMON_UNAUTHORIZED);
        verifyNoInteractions(mapper);
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(mock(UserAuthAccount.class)));
        assertMutationErrors(ErrorCode.FEED_POST_NOT_FOUND);
        verifyNoInteractions(feed, storage);
    }

    private void assertMutationErrors(ErrorCode code) {
        assertError(() -> service.updatePost(7, 55, "수정"), code);
        assertError(() -> service.deletePost(7, 55), code);
        assertError(() -> service.likePost(7, 55), code);
        assertError(() -> service.unlikePost(7, 55), code);
    }

    @Test
    void locksCallerThenAiPostAndCountsAfterEachMutation() {
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(mock(UserAuthAccount.class)));
        when(mapper.selectPostForUpdate(55)).thenReturn(new LockedPost(null, true));
        when(mapper.countLikes(55)).thenReturn(4L, 3L);
        assertThat(service.likePost(7, 55)).isEqualTo(new PostLikeResponse(55, true, 4));
        assertThat(service.unlikePost(7, 55)).isEqualTo(new PostLikeResponse(55, false, 3));
        var order = inOrder(users, mapper);
        order.verify(users).lockAuthAccountById(7);
        order.verify(mapper).selectPostForUpdate(55);
        order.verify(mapper).insertLike(7, 55);
        order.verify(mapper).countLikes(55);
        order.verify(users).lockAuthAccountById(7);
        order.verify(mapper).selectPostForUpdate(55);
        order.verify(mapper).deleteLike(7, 55);
        order.verify(mapper).countLikes(55);
    }

    @Test
    void missingUpdateCountAfterOwnerLockIsAnInternalError() {
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(mock(UserAuthAccount.class)));
        when(mapper.selectPostForUpdate(55)).thenReturn(new LockedPost(7L, false));
        assertError(() -> service.deletePost(7, 55), ErrorCode.COMMON_INTERNAL_ERROR);
        verify(mapper).softDeletePost(55);
    }

    @Test
    void rejectsRepeatedDaysAndPlacesBeforeStoringFiles() {
        var firstDay = new CourseDayRequest(1, List.of(12L));
        for (var days : List.of(
                List.of(firstDay, new CourseDayRequest(1, List.of(13L))),
                List.of(firstDay, new CourseDayRequest(2, List.of(12L))),
                List.of(new CourseDayRequest(2, List.of(13L)), firstDay),
                List.of(new CourseDayRequest(1, List.<Long>of())))) {
            var course = new PostCourseRequest(5L, 0L, days);
            var request = new CreatePostRequest("글", SINGLE, List.of(12L), course);
            assertError(() -> service.createPost(7, request, List.of(first)), ErrorCode.FEED_COURSE_INVALID);
        }
        verifyNoInteractions(storage, mapper, plans, trips);
    }

    @Test
    void rejectsReorderedPlacesAfterLockingTripThenUserAndCleansUploads() {
        prepareUpload();
        when(trips.lockActiveTrip(5L)).thenReturn(true);
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(mock(UserAuthAccount.class)));
        when(plans.getPlanForPostCourse(5L, 7L, 2L)).thenReturn(List.of(new DayPlaces(2, List.of(12L, 13L))));
        var course = new PostCourseRequest(5L, 2L, List.of(new CourseDayRequest(2, List.of(13L, 12L))));
        var request = new CreatePostRequest("글", SINGLE, List.of(12L), course);

        assertError(() -> service.createPost(7, request, List.of(first, second)), ErrorCode.FEED_COURSE_INVALID);
        var order = inOrder(trips, users, plans);
        order.verify(trips).lockActiveTrip(5L);
        order.verify(users).lockAuthAccountById(7L);
        order.verify(plans).getPlanForPostCourse(5L, 7L, 2L);
        verifyNoInteractions(mapper);
        verifyCleanup();
    }

    private void prepareUpload() {
        when(places.getPlaceSummaries(anyList())).thenReturn(Map.of(12L, mock(PlaceSummary.class)));
        when(storage.storeImage(first, "posts")).thenReturn("a");
        when(storage.storeImage(second, "posts")).thenReturn("b");
    }

    private void prepareInsert() {
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(mock(UserAuthAccount.class)));
        when(mapper.insertPost(any())).thenAnswer(call -> {
            call.getArgument(0, NewPost.class).setId(55L);
            return 1;
        });
    }

    private void upload() {
        service.createPost(7, SINGLE_PLACE, List.of(first, second));
    }

    private void verifyCleanup() {
        verify(storage).deleteQuietly("a");
        verify(storage).deleteQuietly("b");
    }

    private void assertError(Runnable action, ErrorCode error) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(error));
    }
}
