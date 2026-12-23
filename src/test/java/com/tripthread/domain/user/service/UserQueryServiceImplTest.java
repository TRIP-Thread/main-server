package com.tripthread.domain.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.feed.service.PostCourseService;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse.PlaceMode;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse.PostImage;
import com.tripthread.domain.user.dto.response.UserProfileResponse;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.domain.user.mapper.UserQueryMapper;
import com.tripthread.domain.user.mapper.UserQueryMapper.ImageRow;
import com.tripthread.domain.user.mapper.UserQueryMapper.PostRow;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class UserQueryServiceImplTest {

    private static final UserSummary VIEWER = new UserSummary(7L, "나", null);

    @Mock
    private UserQueryMapper queries;

    @Mock
    private PostCourseService courses;

    @InjectMocks
    private UserQueryServiceImpl service;

    @Test
    void escapesLikeWildcardsAndEscapeCharacterInBothQueries() {
        when(queries.existsActiveUser(7L)).thenReturn(true);
        when(queries.countUsers("!!!%!_\\", 7L)).thenReturn(21L);
        UserSummary match = new UserSummary(8L, "제주!%_\\", null);
        when(queries.selectUsers("!!!%!_\\", 7L, 20, 20)).thenReturn(List.of(match));

        var result = service.findUsers(7L, "!%_\\", true, 1, 20);

        assertThat(result.items()).containsExactly(match);
        assertThat(result.totalPages()).isEqualTo(2);
        assertThat(result.hasNext()).isFalse();
    }

    @Test
    void checksViewerBeforeShortCircuitingLongSearch() {
        assertThatThrownBy(() -> service.findUsers(7L, "!".repeat(51), false, 0, 20))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_UNAUTHORIZED));
        verify(queries).existsActiveUser(7L);
        verifyNoMoreInteractions(queries);
    }

    @Test
    void rejectsInactiveViewerWithOneProfileQueryPerSelfRequest() {
        assertThatThrownBy(() -> service.getMyProfile(7L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_UNAUTHORIZED));
        assertThatThrownBy(() -> service.getProfile(7, 7))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_UNAUTHORIZED));
        assertThatThrownBy(() -> service.findPosts(7, 7, 0, 20))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_UNAUTHORIZED));
        verify(queries).selectMyProfile(7L);
        verify(queries, times(2)).selectProfile(7L);
        verifyNoMoreInteractions(queries);
    }

    @Test
    void searchesFiftyUnicodeCodePointsEvenWhenTheyUseMoreUtf16Units() {
        String nickname = "🌊".repeat(50);
        when(queries.existsActiveUser(7L)).thenReturn(true);
        when(queries.countUsers(nickname, null)).thenReturn(1L);
        when(queries.selectUsers(nickname, null, 0, 50)).thenReturn(List.of(new UserSummary(8L, nickname, null)));

        var result = service.findUsers(7, nickname, false, 0, 50);

        assertThat(result.items()).extracting(UserSummary::nickname).containsExactly(nickname);
    }

    @Test
    void skipsBothSearchQueriesAboveFiftyCodePoints() {
        when(queries.existsActiveUser(7L)).thenReturn(true);

        var result = service.findUsers(7, "!%_".repeat(17), true, 3, 10);

        assertThat(result.items()).isEmpty();
        assertThat(result.page()).isEqualTo(3);
        assertThat(result.size()).isEqualTo(10);
        assertThat(result.totalElements()).isZero();
        assertThat(result.hasNext()).isFalse();
        verify(queries).existsActiveUser(7L);
        verifyNoMoreInteractions(queries);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, Integer.MAX_VALUE})
    void skipsUserListQueryAtOrBeyondTotal(int page) {
        when(queries.existsActiveUser(7L)).thenReturn(true);
        when(queries.countUsers("제주", 7L)).thenReturn(20L);

        var result = service.findUsers(7, "제주", true, page, 20);

        assertThat(result.items()).isEmpty();
        assertThat(result.totalElements()).isEqualTo(20);
        verify(queries).existsActiveUser(7L);
        verify(queries).countUsers("제주", 7L);
        verifyNoMoreInteractions(queries);
    }

    @Test
    void returnsEmptyPageWithoutLoadingImagesOrOverflowingOffset() {
        when(queries.selectProfile(7L)).thenReturn(Optional.of(new UserProfileResponse(7L, "나", null, 3)));

        var result = service.findPosts(7, 7, Integer.MAX_VALUE, 50);

        assertThat(result.items()).isEmpty();
        assertThat(result.totalElements()).isEqualTo(3);
        assertThat(result.hasNext()).isFalse();
        verifyNoMoreInteractions(queries);
    }

    @Test
    void groupsImagesByPostWithoutChangingPageOrImageOrder() {
        LocalDateTime now = LocalDateTime.parse("2026-12-11T19:02:00");
        when(queries.selectProfile(7L)).thenReturn(Optional.of(new UserProfileResponse(7L, "나", null, 2)));
        when(queries.selectPosts(7, 7, 0, 20)).thenReturn(List.of(
                new PostRow(9, false, "코스", PlaceMode.MULTI, 2, false, now, now),
                new PostRow(5, false, "카페", PlaceMode.SINGLE, 1, true, now, now)));
        when(queries.selectImages(List.of(9L, 5L))).thenReturn(List.of(
                new ImageRow(5, 50, "/a", 1, 1, "카페", PlaceCategory.CAFE),
                new ImageRow(9, 92, "/b", 1, 2, "바다", PlaceCategory.ATTRACTION),
                new ImageRow(9, 91, "/c", 2, 1, "카페", PlaceCategory.CAFE)));

        var items = service.findPosts(7, 7, 0, 20).items();

        assertThat(items).extracting(UserPostSummaryResponse::postId).containsExactly(9L, 5L);
        assertThat(items).allSatisfy(post -> {
            assertThat(post.author()).isEqualTo(VIEWER);
            assertThat(post.mine()).isTrue();
        });
        assertThat(items.getFirst().images()).extracting(PostImage::postImageId).containsExactly(92L, 91L);
        assertThat(items.getLast().images()).extracting(PostImage::postImageId).containsExactly(50L);
    }
}
