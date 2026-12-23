package com.tripthread.domain.feed.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.feed.dto.response.CourseSummary;
import com.tripthread.domain.feed.enums.PostPlaceMode;
import com.tripthread.domain.feed.mapper.FeedMapper;
import com.tripthread.domain.feed.mapper.FeedMapper.ImageRow;
import com.tripthread.domain.feed.mapper.FeedMapper.PostRow;
import com.tripthread.domain.feed.mapper.FeedMapper.ShareRow;
import com.tripthread.domain.place.dto.PlaceSummary;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FeedServiceImplTest {

    @Mock private FeedMapper mapper;
    @Mock private PostCourseService courses;
    @Mock private PlaceService places;
    @InjectMocks private FeedServiceImpl service;

    @Test
    void loadsAllImagesOnceAndPreservesPostOrderAndViewerState() {
        var at = LocalDateTime.of(2026, 12, 11, 12, 0);
        when(mapper.countPosts()).thenReturn(5L);
        when(mapper.selectPosts(700, 2, 2)).thenReturn(List.of(
                new PostRow(9, false, 700L, "여행자", null, "방문", PostPlaceMode.MULTI, 2, true, at, at),
                new PostRow(5, true, null, null, null, "추천", PostPlaceMode.SINGLE, 1, false, at, at)));
        when(mapper.selectImages(List.of(9L, 5L))).thenReturn(List.of(
                new ImageRow(5, 1, "ai", 1, 8, "공원", PlaceCategory.ATTRACTION, "길", "park"),
                new ImageRow(9, 3, "a", 1, 8, "공원", PlaceCategory.ATTRACTION, "길", "park"),
                new ImageRow(9, 2, "b", 2, 4, "카페", PlaceCategory.CAFE, "로", "cafe")));

        when(courses.getSummaries(List.of(9L, 5L))).thenReturn(Map.of(9L, new CourseSummary(2, 7)));
        var page = service.findPosts(700, 1, 2);
        assertThat(page.hasNext()).isTrue();
        var mine = page.items().getFirst();
        assertThat(mine.author().nickname()).isEqualTo("여행자");
        assertThat(mine.mine()).isTrue();
        assertThat(mine.courseSummary()).isEqualTo(new CourseSummary(2, 7));
        assertThat(mine.liked()).isTrue();
        assertThat(mine.likeCount()).isEqualTo(2);
        assertThat(mine.images()).extracting(i -> i.place().placeId()).containsExactly(8L, 4L);
        assertThat(mine.createdAt()).isEqualTo(OffsetDateTime.parse("2026-12-11T12:00:00+09:00"));
        var ai = page.items().getLast();
        assertThat(ai.aiGenerated()).isTrue();
        assertThat(ai.author()).isNull();
        assertThat(ai.courseSummary()).isNull();
        assertThat(ai.mine()).isFalse();
        assertThat(ai.liked()).isFalse();
        verify(mapper).selectImages(List.of(9L, 5L));
        verify(courses).getSummaries(List.of(9L, 5L));
        verifyNoMoreInteractions(courses);
    }

    @Test
    void outOfRangePageDoesNotOverflowOrLoadImages() {
        when(mapper.countPosts()).thenReturn(3L);
        var page = service.findPosts(7, Integer.MAX_VALUE, 50);
        assertThat(page.items()).isEmpty();
        assertThat(page.totalElements()).isEqualTo(3);
        verify(mapper).countPosts();
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void skipsImageQueryWhenLastPageEmptiesAfterCount() {
        when(mapper.countPosts()).thenReturn(21L);
        when(mapper.selectPosts(7, 20, 20)).thenReturn(List.of());

        var page = service.findPosts(7, 1, 20);

        assertThat(page.items()).isEmpty();
        assertThat(page.totalElements()).isEqualTo(21);
        verify(mapper).countPosts();
        verify(mapper).selectPosts(7, 20, 20);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void missingPostStopsBeforeImageQuery() {
        assertThatThrownBy(() -> service.getPost(7, 12))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FEED_POST_NOT_FOUND));
        verify(mapper).selectPost(7, 12);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void emptyShareIdsSkipQueries() {
        assertThat(service.getPostShareDataByIds(List.of())).isEmpty();
        verifyNoInteractions(mapper, places);
    }

    @Test
    void missingAndDeletedSharesNeedNoPlaceLookup() {
        when(mapper.selectShareRows(List.of(1L))).thenReturn(List.of());
        when(mapper.selectShareRows(List.of(2L))).thenReturn(List.of(
                new ShareRow(2, true, null, null, null, null)));

        assertThat(service.getPostShareData(1L)).isNull();
        assertThat(service.getPostShareData(2L).deleted()).isTrue();
        verifyNoInteractions(places);
    }

    @Test
    void inconsistentPlaceReferenceCannotProducePartialShare() {
        when(mapper.selectShareRows(List.of(1L))).thenReturn(List.of(
                new ShareRow(1, false, "나", "본문", "first", 8L)));
        when(places.getPlaceSummaries(List.of(8L))).thenReturn(Map.of());

        assertThatThrownBy(() -> service.getPostShareData(1L))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMON_INTERNAL_ERROR));
    }

    @Test
    void batchesShareTargetsAndKeepsFirstOccurrenceOrderWithinEachPost() {
        var park = new PlaceSummary(8L, "공원", PlaceCategory.ATTRACTION, "park", BigDecimal.ONE, BigDecimal.TEN);
        var cafe = new PlaceSummary(4L, "카페", PlaceCategory.CAFE, "cafe", BigDecimal.ONE, BigDecimal.TEN);
        when(mapper.selectShareRows(List.of(1L, 2L, 3L, 4L))).thenReturn(List.of(
                new ShareRow(1, false, "나", "본문", "first", 8L),
                new ShareRow(1, false, "나", "본문", "next", 4L),
                new ShareRow(1, false, "나", "본문", "last", 8L),
                new ShareRow(2, true, null, null, null, null),
                new ShareRow(3, false, null, "추천", "ai", 4L)));
        when(places.getPlaceSummaries(List.of(8L, 4L))).thenReturn(Map.of(4L, cafe, 8L, park));

        var result = service.getPostShareDataByIds(List.of(1L, 2L, 3L, 4L, 1L));
        assertThat(result).doesNotContainKey(4L);
        assertThat(result.get(1L).placeIds()).containsExactly(8L, 4L);
        assertThat(result.get(1L).thumbnailUrl()).isEqualTo("first");
        assertThat(result.get(1L).authorNickname()).isEqualTo("나");
        assertThat(result.get(1L).contentPreview()).isEqualTo("본문");
        assertThat(result.get(2L).deleted()).isTrue();
        assertThat(result.get(2L).places()).isEmpty();
        assertThat(result.get(3L).deleted()).isFalse();
        assertThat(result.get(3L).authorNickname()).isNull();
        assertThat(result.get(3L).places()).containsExactly(cafe);
        verify(places).getPlaceSummaries(List.of(8L, 4L));
        verifyNoMoreInteractions(places);
    }
}
