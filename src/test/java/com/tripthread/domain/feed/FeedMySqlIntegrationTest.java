package com.tripthread.domain.feed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.domain.feed.dto.PostShareData;
import com.tripthread.domain.feed.dto.response.PostLikeResponse;
import com.tripthread.domain.feed.dto.response.PostSummaryResponse;
import com.tripthread.domain.feed.dto.response.PostSummaryResponse.SummaryImage;
import com.tripthread.domain.feed.service.FeedCommandService;
import com.tripthread.domain.feed.service.FeedService;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "FEED_IT_DB_URL", matches = "jdbc:mysql://[^/]+/feed_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=feed-read-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=feed-read-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
@Transactional
class FeedMySqlIntegrationTest {

    @Autowired private FeedService feed;
    @Autowired private FeedCommandService commands;
    @Autowired private PlaceService places;
    @Autowired private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("FEED_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("FEED_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("FEED_IT_DB_PASSWORD"));
    }

    @BeforeEach
    void insertFixtures() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("feed_it_[a-z0-9_]+");
        jdbc.update("""
                INSERT INTO users (id, email, nickname, password_hash, deleted_at) VALUES
                (7, 'me@example.com', '나', 'unused', NULL),
                (8, 'you@example.com', '친구', 'unused', NULL),
                (9, 'gone@example.com', '탈퇴', 'unused', NOW())
                """);
        jdbc.update("""
                INSERT INTO places (id, external_id, name, region, category, address, latitude, longitude, thumbnail_url)
                VALUES (12, 'a', '카페', '제주', 'CAFE', '해안로', 33.2345678, 126.5, 'cafe.jpg'),
                       (13, 'b', '식당', '제주', 'RESTAURANT', '중앙로', 33.1, 126.6, 'food.jpg')
                """);
        jdbc.update("""
                INSERT INTO posts (id, author_id, content, is_ai_generated, place_mode, created_at, deleted_at) VALUES
                (1, NULL, '추천', TRUE, 'SINGLE', '2026-12-11 12:00:00', NULL),
                (2, 7, '방문', FALSE, 'MULTI', '2026-12-11 12:00:00', NULL),
                (3, 7, '삭제', FALSE, 'SINGLE', NOW(), NOW()),
                (4, 9, '탈퇴', FALSE, 'SINGLE', NOW(), NULL),
                (5, 8, '예전 방문', FALSE, 'SINGLE', '2026-12-10 12:00:00', NULL),
                (6, NULL, '삭제된 추천', TRUE, 'SINGLE', NOW(), NOW())
                """);
        jdbc.update("""
                INSERT INTO post_images (post_id, place_id, image_url, sort_order) VALUES
                (1, 12, 'ai', 1), (2, 13, 'c', 3), (2, 13, 'a', 1), (2, 12, 'b', 2),
                (3, 12, 'deleted', 1), (4, 12, 'gone', 1), (5, 12, 'old', 1), (6, 13, 'deleted-ai', 1)
                """);
        jdbc.update("INSERT INTO post_likes (user_id, post_id) VALUES (7, 2), (8, 2), (8, 1)");
    }

    @Test
    void missingDeletedAndWithdrawnTakePriorityOverOwnership() {
        for (long id : List.of(3L, 4L, 6L, 99L)) {
            assertError(() -> commands.updatePost(8, id, "수정"), ErrorCode.FEED_POST_NOT_FOUND);
            assertError(() -> commands.deletePost(8, id), ErrorCode.FEED_POST_NOT_FOUND);
            assertError(() -> commands.likePost(8, id), ErrorCode.FEED_POST_NOT_FOUND);
            assertError(() -> commands.unlikePost(8, id), ErrorCode.FEED_POST_NOT_FOUND);
        }
        for (long id : List.of(1L, 5L)) {
            assertError(() -> commands.updatePost(7, id, "수정"), ErrorCode.FEED_FORBIDDEN);
            assertError(() -> commands.deletePost(7, id), ErrorCode.FEED_FORBIDDEN);
        }
        assertError(() -> commands.updatePost(7, 3, "수정"), ErrorCode.FEED_POST_NOT_FOUND);
        assertError(() -> commands.deletePost(7, 3), ErrorCode.FEED_POST_NOT_FOUND);
        assertError(() -> commands.updatePost(9, 1, "수정"), ErrorCode.COMMON_UNAUTHORIZED);
        assertError(() -> commands.deletePost(9, 99), ErrorCode.COMMON_UNAUTHORIZED);
        assertError(() -> commands.likePost(9, 1), ErrorCode.COMMON_UNAUTHORIZED);
        assertError(() -> commands.unlikePost(9, 1), ErrorCode.COMMON_UNAUTHORIZED);
    }

    @Test
    void missingAuthorIsForbiddenForMutationEvenWithoutAiFlag() {
        jdbc.update("INSERT INTO posts (id, content, is_ai_generated) VALUES (10, '작성자 없음', FALSE)");
        assertError(() -> commands.updatePost(7, 10, "수정"), ErrorCode.FEED_FORBIDDEN);
        assertError(() -> commands.deletePost(7, 10), ErrorCode.FEED_FORBIDDEN);
        assertError(() -> commands.likePost(7, 10), ErrorCode.FEED_POST_NOT_FOUND);
    }

    @Test
    void aiLikesAreIdempotentAndIncludeOtherUsers() {
        for (int i = 0; i < 2; i++) {
            assertThat(commands.likePost(7, 1)).isEqualTo(new PostLikeResponse(1, true, 2));
        }
        assertThat(feed.getPost(7, 1).liked()).isTrue();
        for (int i = 0; i < 2; i++) {
            assertThat(commands.unlikePost(7, 1)).isEqualTo(new PostLikeResponse(1, false, 1));
        }
        assertThat(feed.getPost(7, 1).liked()).isFalse();
        assertThat(feed.getPost(8, 1).liked()).isTrue();
    }

    private void assertError(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    @Test
    void pagesVisiblePostsByDateAndIdBeforeLoadingSortedImages() {
        var page = feed.findPosts(7, 0, 2);
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.items()).extracting(PostSummaryResponse::postId).containsExactly(2L, 1L);
        assertThat(feed.findPosts(7, 1, 2).items()).extracting(PostSummaryResponse::postId).containsExactly(5L);
        var mine = page.items().getFirst();
        assertThat(mine.mine()).isTrue();
        assertThat(mine.likeCount()).isEqualTo(2);
        assertThat(mine.liked()).isTrue();
        assertThat(mine.images()).extracting(SummaryImage::imageUrl).containsExactly("a", "b", "c");
        assertThat(mine.images()).extracting(i -> i.place().placeId()).containsExactly(13L, 12L, 13L);
        var ai = page.items().getLast();
        assertThat(ai.aiGenerated()).isTrue();
        assertThat(ai.mine()).isFalse();
        assertThat(ai.author()).isNull();
        assertThat(ai.likeCount()).isOne();
        assertThat(ai.liked()).isFalse();
        assertThat(feed.getPost(8, 1).liked()).isTrue();
        var detail = feed.getPost(8, 2);
        assertThat(detail.mine()).isFalse();
        assertThat(detail.images().getFirst().place().address()).isEqualTo("중앙로");
        assertThat(detail.images().getFirst().place().thumbnailUrl()).isEqualTo("food.jpg");
    }

    @Test
    void distinguishesMissingFromDeletedAndWithdrawnWithoutExposingContent() {
        for (long id : List.of(3L, 4L, 6L, 99L)) {
            assertThatThrownBy(() -> feed.getPost(7, id))
                    .isInstanceOfSatisfying(BusinessException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FEED_POST_NOT_FOUND));
        }
        assertThat(feed.getPostShareData(99L)).isNull();
        for (long id : List.of(3L, 4L, 6L)) {
            assertThat(feed.getPostShareData(id)).isEqualTo(new PostShareData(id, true, null, null, null, List.of()));
        }
    }

    @Test
    void sharesUniquePlacesInFirstImageOrderAndKeepsAiAvailable() {
        var post = feed.getPostShareData(2L);
        assertThat(post.placeIds()).containsExactly(13L, 12L);
        assertThat(post.thumbnailUrl()).isEqualTo("a");
        assertThat(post.authorNickname()).isEqualTo("나");
        assertThat(post.contentPreview()).isEqualTo("방문");

        var batch = feed.getPostShareDataByIds(List.of(2L, 1L, 3L, 2L, 99L));
        assertThat(batch).containsOnlyKeys(1L, 2L, 3L);
        assertThat(batch.get(2L)).isEqualTo(post);
        assertThat(batch.get(1L).authorNickname()).isNull();
        assertThat(batch.get(1L).deleted()).isFalse();
        assertThat(batch.get(1L).placeIds()).containsExactly(12L);
        assertThat(batch.get(3L).deleted()).isTrue();
    }

    @Test
    void resolvesSharedPlacesByIdWithExactCoordinates() {
        var result = places.getPlaceSummaries(List.of(13L, 12L, 99L, 12L));
        assertThat(result).containsOnlyKeys(12L, 13L);
        var cafe = result.get(12L);
        assertThat(cafe.name()).isEqualTo("카페");
        assertThat(cafe.category()).isEqualTo(PlaceCategory.CAFE);
        assertThat(cafe.thumbnailUrl()).isEqualTo("cafe.jpg");
        assertThat(cafe.latitude()).isEqualByComparingTo("33.2345678");
        assertThat(cafe.longitude()).isEqualByComparingTo("126.5");
    }
}
