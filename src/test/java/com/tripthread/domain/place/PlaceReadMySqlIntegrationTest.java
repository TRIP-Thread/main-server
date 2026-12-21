package com.tripthread.domain.place;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripthread.domain.place.dto.response.PlaceListItem;
import com.tripthread.domain.place.dto.response.PlacePostResponse;
import com.tripthread.domain.place.dto.response.PlacePostResponse.PostImage;
import com.tripthread.domain.place.mapper.PlaceAiSeedMapper;
import com.tripthread.domain.place.service.PlaceService;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.mybatis.spring.SqlSessionTemplate;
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
@EnabledIfEnvironmentVariable(
        named = "PLACE_READ_IT_DB_URL",
        matches = "jdbc:mysql://[^/]+/place_read_it_[a-z0-9_]+(\\?.*)?"
)
@SpringBootTest(properties = {
        "app.jwt.secret=place-read-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=place-read-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
@Transactional
class PlaceReadMySqlIntegrationTest {

    @Autowired private PlaceService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private SqlSessionTemplate sqlSession;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("PLACE_READ_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("PLACE_READ_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("PLACE_READ_IT_DB_PASSWORD"));
    }

    @BeforeEach
    void insertFixtures() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("place_read_it_[a-z0-9_]+");
        jdbc.update("""
                INSERT INTO users (id, email, nickname, password_hash, deleted_at) VALUES
                (7, 'me@example.com', '나', 'unused', NULL),
                (8, 'you@example.com', '친구', 'unused', NULL),
                (9, 'gone@example.com', '탈퇴', 'unused', NOW())
                """);
        jdbc.update("""
                INSERT INTO places (id, external_id, name, region, category, address,
                                    latitude, longitude, thumbnail_url)
                VALUES (12, 'a', '바다%카페', '제주 서귀포시', 'CAFE', '해안로 1', 33.2345678, 126.5, 'a.jpg'),
                       (13, 'b', '바다식당', '제주 서귀포시', 'RESTAURANT', '중앙로 2', 33.1, 126.6, 'b.jpg'),
                       (14, 'c', '공원', '제주 제주시', 'ATTRACTION', '해안로 3', 33.2, 126.7, 'c.jpg')
                """);
        jdbc.update("INSERT INTO place_bookmarks (user_id, place_id) VALUES (7, 12)");
    }

    @Test
    void searchesLiteralSubstringsAndAppliesSameFiltersToCountAndItems() {
        var page = service.findPlaces(7, "해안", null, null, 0, 1);
        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.hasNext()).isTrue();
        assertThat(page.items().getFirst().bookmarked()).isTrue();
        assertThat(service.findPlaces(7, "해안", null, null, 1, 1).items())
                .extracting(PlaceListItem::placeId).containsExactly(14L);
        assertThat(service.findPlaces(8, "%", null, null, 0, 20).items())
                .singleElement().satisfies(place -> {
                    assertThat(place.placeId()).isEqualTo(12);
                    assertThat(place.bookmarked()).isFalse();
                });
        assertThat(service.findPlaces(7, "귀포", null, null, 0, 20).totalElements()).isEqualTo(2);
        var filtered = service.findPlaces(7, "바다", "RESTAURANT", "제주 서귀포시", 0, 20);
        assertThat(filtered.totalElements()).isOne();
        assertThat(filtered.items()).extracting(PlaceListItem::placeId).containsExactly(13L);
        assertThat(service.findPlaces(7, null, null, "서귀포시", 0, 20).items()).isEmpty();
    }

    @Test
    void readsOptionalCachedSummaryAndPersonalState() {
        jdbc.update("""
                INSERT INTO place_ai_summaries (place_id, summary_text, generated_at)
                VALUES (12, '바다 전망', '2026-12-11 12:00:00')
                """);
        var detail = service.getPlace(7, 12);
        assertThat(detail.latitude()).isEqualByComparingTo("33.2345678");
        assertThat(detail.bookmarked()).isTrue();
        assertThat(detail.aiSummary().summaryText()).isEqualTo("바다 전망");
        assertThat(detail.aiSummary().summaryType()).isEqualTo("INITIAL");
        assertThat(detail.aiSummary().generatedAt()).isEqualTo(OffsetDateTime.parse("2026-12-11T12:00:00+09:00"));
        assertThat(service.getPlace(8, 12).bookmarked()).isFalse();
        assertThat(service.getPlace(7, 13).aiSummary()).isNull();
    }

    @Test
    void readsSeededSummaryAtCorrectInstantWithUtcDatabaseSession() {
        String originalTimeZone = jdbc.queryForObject("SELECT @@session.time_zone", String.class);
        jdbc.update("SET SESSION time_zone = '+00:00'");
        try {
            Instant before = Instant.now().truncatedTo(ChronoUnit.SECONDS);
            PlaceAiSeedMapper seeder = sqlSession.getMapper(PlaceAiSeedMapper.class);
            assertThat(seeder.insertMissingSummary(12, "바다 전망", "test")).isOne();
            OffsetDateTime generatedAt = service.getPlace(7, 12).aiSummary().generatedAt();

            assertThat(generatedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
            assertThat(generatedAt.toInstant()).isBetween(before, Instant.now());
        } finally {
            jdbc.update("SET SESSION time_zone = ?", originalTimeZone);
        }
    }

    @Test
    void pagesDistinctVisiblePostsBeforeLoadingAllImagesInDisplayOrder() {
        jdbc.update("""
                INSERT INTO posts (id, author_id, content, is_ai_generated, place_mode, created_at, deleted_at) VALUES
                (1, NULL, '추천', TRUE, 'SINGLE', '2026-12-11 12:00:00', NULL),
                (2, 7, '방문', FALSE, 'MULTI', '2026-12-11 12:00:00', NULL),
                (3, 7, '삭제', FALSE, 'SINGLE', NOW(), NOW()),
                (4, 9, '탈퇴', FALSE, 'SINGLE', NOW(), NULL),
                (5, 8, '다른 장소', FALSE, 'SINGLE', NOW(), NULL),
                (6, 8, '예전 방문', FALSE, 'SINGLE', '2026-12-10 12:00:00', NULL)
                """);
        jdbc.update("""
                INSERT INTO post_images (post_id, place_id, image_url, sort_order) VALUES
                (1, 12, 'ai', 1), (2, 12, 'c', 3), (2, 12, 'a', 1), (2, 13, 'b', 2),
                (3, 12, 'deleted', 1), (4, 12, 'gone', 1), (5, 13, 'unrelated', 1), (6, 12, 'old', 1)
                """);
        jdbc.update("INSERT INTO post_likes (user_id, post_id) VALUES (7, 2), (8, 2), (8, 1)");

        var page = service.findPosts(7, 12, 0, 2);
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.items()).extracting(PlacePostResponse::postId).containsExactly(2L, 1L);
        var post = page.items().getFirst();
        assertThat(post.author().nickname()).isEqualTo("나");
        assertThat(post.mine()).isTrue();
        assertThat(post.likeCount()).isEqualTo(2);
        assertThat(post.liked()).isTrue();
        assertThat(post.images()).extracting(PostImage::imageUrl).containsExactly("a", "b", "c");
        assertThat(post.images().get(1).place().placeId()).isEqualTo(13);
        var ai = page.items().getLast();
        assertThat(ai.aiGenerated()).isTrue();
        assertThat(ai.author()).isNull();
        assertThat(ai.mine()).isFalse();
        assertThat(ai.liked()).isFalse();
        assertThat(service.findPosts(7, 12, 1, 2).items()).extracting(PlacePostResponse::postId).containsExactly(6L);
        assertThat(service.findPosts(8, 12, 0, 1).items().getFirst().mine()).isFalse();
        assertThat(service.findPosts(7, 14, 0, 20).items()).isEmpty();
    }
}
