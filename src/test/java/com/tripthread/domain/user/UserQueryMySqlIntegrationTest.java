package com.tripthread.domain.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse.PostImage;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.domain.user.service.UserQueryService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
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
@EnabledIfEnvironmentVariable(named = "USER_IT_DB_URL", matches = "jdbc:mysql://[^/]+/user_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=user-query-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=user-query-integration-test"
})
@Transactional
class UserQueryMySqlIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserQueryService service;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("USER_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("USER_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("USER_IT_DB_PASSWORD"));
    }

    @BeforeEach
    void insertFixturesInIsolatedSchema() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("user_it_[a-z0-9_]+");
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, nickname, deleted_at) VALUES
                (1, 'viewer@example.test', 'fixture', '제주나', NULL),
                (2, 'author@example.test', 'fixture', ?, NULL),
                (3, 'other@example.test', 'fixture', '제주123', NULL),
                (4, 'gone@example.test', 'fixture', '제주!%_탈퇴', NOW())
                """, "제주!%_\\바다");
    }

    @Test
    void matchesLiteralWildcardsAndCountsOnlyIncludedActiveUsers() {
        for (String needle : new String[]{"%", "_", "!", "!%_\\"}) {
            var result = service.findUsers(1, needle, true, 0, 20);
            assertThat(result.totalElements()).isOne();
            assertThat(result.items()).extracting(UserSummary::userId).containsExactly(2L);
        }
        var excluded = service.findUsers(1, "제주", true, 0, 20);
        assertThat(excluded.totalElements()).isEqualTo(2);
        assertThat(excluded.items()).extracting(UserSummary::userId).containsExactly(2L, 3L);
    }

    @Test
    void ordersUsersByNicknameAcrossPageBoundaryIncludingViewer() {
        var first = service.findUsers(1, "제주", false, 0, 2);
        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.hasNext()).isTrue();
        assertThat(first.items()).extracting(UserSummary::userId).containsExactly(2L, 3L);

        var second = service.findUsers(1, "제주", false, 1, 2);
        assertThat(second.totalElements()).isEqualTo(3);
        assertThat(second.hasNext()).isFalse();
        assertThat(second.items()).extracting(UserSummary::userId).containsExactly(1L);
    }

    @Test
    void rejectsWithdrawnViewerOnSelfLookupsAndSearch() {
        assertThatThrownBy(() -> service.getProfile(4, 4))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_UNAUTHORIZED));
        assertThatThrownBy(() -> service.findPosts(4, 4, 0, 20))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_UNAUTHORIZED));
        assertThatThrownBy(() -> service.findUsers(4, "제주", true, 0, 20))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_UNAUTHORIZED));
    }

    @Test
    void distinguishesWithdrawnAuthorFromActiveAuthorWithNoPosts() {
        assertThat(service.findPosts(1, 3, 0, 20).items()).isEmpty();
        assertThatThrownBy(() -> service.getProfile(1, 4))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_FOUND));
        assertThatThrownBy(() -> service.findPosts(1, 4, 0, 20))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_FOUND));
    }

    @Test
    void countsAndPagesPostsBeforeJoiningImagesAndComputesViewerLikes() {
        jdbc.update("""
                INSERT INTO places
                    (id, external_id, name, region, category, address, latitude, longitude, thumbnail_url)
                VALUES (11, '11', '바다', '제주', 'ATTRACTION', '제주', 33, 126, '/sea'),
                       (12, '12', '카페', '제주', 'CAFE', '제주', 33, 126, '/cafe')
                """);
        jdbc.update("INSERT INTO place_bookmarks (user_id, place_id) VALUES (2, 11), (1, 12)");
        jdbc.update("""
                INSERT INTO posts (id, author_id, content, place_mode, created_at, deleted_at) VALUES
                (21, 2, '두 번째', 'SINGLE', '2026-12-11 18:30:00', NULL),
                (22, 2, '첫 번째', 'MULTI', '2026-12-11 18:30:00', NULL),
                (23, 2, '삭제', 'SINGLE', '2026-12-12 18:30:00', NOW()),
                (24, 1, '다른 작성자', 'SINGLE', '2026-12-12 18:30:00', NULL),
                (25, 2, '이전 글', 'SINGLE', '2026-12-10 18:30:00', NULL)
                """);
        jdbc.update("""
                INSERT INTO post_images (id, post_id, place_id, image_url, sort_order) VALUES
                (31, 22, 12, '/2', 2), (32, 22, 11, '/1', 1), (33, 21, 11, '/3', 1), (34, 25, 12, '/4', 1)
                """);
        jdbc.update("INSERT INTO post_likes (user_id, post_id) VALUES (1, 22), (3, 22), (2, 21)");

        var me = service.getMyProfile(2);
        assertThat(me.email()).isEqualTo("author@example.test");
        assertThat(me.postCount()).isEqualTo(3);
        assertThat(me.bookmarkedPlaceCount()).isOne();
        assertThat(service.getProfile(1, 2).postCount()).isEqualTo(3);

        var first = service.findPosts(1, 2, 0, 1);
        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(first.hasNext()).isTrue();
        assertThat(first.items()).singleElement().satisfies(post -> {
            assertThat(post.postId()).isEqualTo(22);
            assertThat(post.mine()).isFalse();
            assertThat(post.liked()).isTrue();
            assertThat(post.likeCount()).isEqualTo(2);
            assertThat(post.createdAt()).isEqualTo("2026-12-11T18:30:00+09:00");
            assertThat(post.images()).extracting(PostImage::postImageId).containsExactly(32L, 31L);
            assertThat(post.images().getLast().place().category()).isEqualTo(PlaceCategory.CAFE);
        });
        var next = service.findPosts(1, 2, 1, 1);
        assertThat(next.items().getFirst().postId()).isEqualTo(21);
        assertThat(next.items().getFirst().liked()).isFalse();

        var own = service.findPosts(2, 2, 0, 20).items();
        assertThat(own).extracting(UserPostSummaryResponse::postId).containsExactly(22L, 21L, 25L);
        assertThat(own).allMatch(UserPostSummaryResponse::mine);
        assertThat(own.getFirst().liked()).isFalse();
    }
}
