package com.tripthread.domain.place.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.mapper.PlaceMapper;
import com.tripthread.domain.place.mapper.PlaceMapper.Filter;
import com.tripthread.domain.place.mapper.PlaceMapper.ImageRow;
import com.tripthread.domain.place.mapper.PlaceMapper.PostRow;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PlaceServiceImplTest {

    @Mock private PlaceMapper mapper;
    @InjectMocks private PlaceServiceImpl service;

    @ParameterizedTest
    @EnumSource(PlaceCategory.class)
    void normalizesFiltersAndReturnsEmptyPageWhenNothingMatches(PlaceCategory category) {
        var result = service.findPlaces(7, "  바다 ", category.name(), " 제주 ", 0, 50);

        assertThat(result.items()).isEmpty();
        assertThat(result.totalPages()).isZero();
        verify(mapper).countPlaces(new Filter("바다", category, "제주"));
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void largePageDoesNotOverflowOrRepeatEarlierItems() {
        Filter filter = new Filter(null, null, null);
        when(mapper.countPlaces(filter)).thenReturn(10L);

        var result = service.findPlaces(7, " ", null, "", Integer.MAX_VALUE, 50);

        assertThat(result.items()).isEmpty();
        assertThat(result.totalElements()).isEqualTo(10);
        assertThat(result.hasNext()).isFalse();
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void existingPlaceWithoutPostsReturnsEmptyPageWithoutQueryingImages() {
        when(mapper.existsPlace(12)).thenReturn(true);

        var result = service.findPosts(7, 12, 0, 20);

        assertThat(result.items()).isEmpty();
        verify(mapper).countPosts(12);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void skipsImageQueryWhenPostPageIsEmptyDespitePositiveCount() {
        when(mapper.existsPlace(12)).thenReturn(true);
        when(mapper.countPosts(12)).thenReturn(21L);
        when(mapper.selectPosts(7, 12, 20, 20)).thenReturn(List.of());

        var result = service.findPosts(7, 12, 1, 20);

        assertThat(result.items()).isEmpty();
        assertThat(result.page()).isEqualTo(1);
        assertThat(result.size()).isEqualTo(20);
        assertThat(result.totalElements()).isEqualTo(21);
        verify(mapper).selectPosts(7, 12, 20, 20);
        verify(mapper, never()).selectImages(anyList());
    }

    @Test
    void returnsEmptyImagesOnlyForPostWithoutImageRows() {
        var time = LocalDateTime.of(2026, 12, 10, 12, 30);
        when(mapper.existsPlace(12)).thenReturn(true);
        when(mapper.countPosts(12)).thenReturn(2L);
        when(mapper.selectPosts(7, 12, 0, 20)).thenReturn(List.of(
                new PostRow(9, false, 7L, "나", null, "여행", "SINGLE", 1, false, time, time),
                new PostRow(5, false, 8L, "친구", null, "풍경", "SINGLE", 0, false, time, time)));
        when(mapper.selectImages(List.of(9L, 5L))).thenReturn(List.of(
                new ImageRow(5, 1, "a", 1, 12, "바다", PlaceCategory.ATTRACTION)));

        var posts = service.findPosts(7, 12, 0, 20).items();

        assertThat(posts).hasSize(2);
        assertThat(posts.getFirst().postId()).isEqualTo(9);
        assertThat(posts.getFirst().images()).isEmpty();
        assertThat(posts.getLast().images().getFirst().postImageId()).isEqualTo(1);
    }

    @Test
    void associatesImagesByPostIdWhilePreservingPageOrderAndOwnership() {
        LocalDateTime time = LocalDateTime.of(2026, 12, 10, 12, 30);
        when(mapper.existsPlace(12)).thenReturn(true);
        when(mapper.countPosts(12)).thenReturn(2L);
        when(mapper.selectPosts(7, 12, 0, 20)).thenReturn(List.of(
                new PostRow(9, false, 7L, "나", null, "여행", "MULTI", 1, false, time, time),
                new PostRow(5, false, 8L, "친구", null, "풍경", "SINGLE", 0, false, time, time)));
        when(mapper.selectImages(List.of(9L, 5L))).thenReturn(List.of(
                new ImageRow(5, 1, "a", 1, 12, "바다", PlaceCategory.ATTRACTION),
                new ImageRow(9, 3, "b", 1, 12, "바다", PlaceCategory.ATTRACTION),
                new ImageRow(9, 2, "c", 2, 15, "카페", PlaceCategory.CAFE)));

        var posts = service.findPosts(7, 12, 0, 20).items();

        assertThat(posts.getFirst().mine()).isTrue();
        assertThat(posts.getFirst().images()).extracting(image -> image.place().placeId()).containsExactly(12L, 15L);
        assertThat(posts.getLast().mine()).isFalse();
        assertThat(posts.getLast().images().getFirst().postImageId()).isEqualTo(1);
    }
}
