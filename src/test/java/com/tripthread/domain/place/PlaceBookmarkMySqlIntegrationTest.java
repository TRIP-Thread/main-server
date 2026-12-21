package com.tripthread.domain.place;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripthread.domain.place.dto.response.BookmarkedPlaceItem;
import com.tripthread.domain.place.dto.response.PlaceBookmarkResponse;
import com.tripthread.domain.place.service.PlaceService;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

// db/schema.sql을 적용한 빈 전용 스키마에서 실행한다.
@Tag("integration")
@EnabledIfEnvironmentVariable(
        named = "PLACE_BOOKMARK_IT_DB_URL",
        matches = "jdbc:mysql://[^/]+/place_bookmark_it_[a-z0-9_]+(\\?.*)?"
)
@SpringBootTest(properties = {
        "app.jwt.secret=place-bookmark-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=place-bookmark-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
class PlaceBookmarkMySqlIntegrationTest {

    @Autowired private PlaceService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transactions;
    private boolean fixturesInserted;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("PLACE_BOOKMARK_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("PLACE_BOOKMARK_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("PLACE_BOOKMARK_IT_DB_PASSWORD"));
    }

    @BeforeEach
    void insertFixtures() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("place_bookmark_it_[a-z0-9_]+");
        // 동시 호출의 각 트랜잭션에서 같은 회원과 장소를 볼 수 있도록 먼저 커밋한다.
        transactions.executeWithoutResult(status -> {
            jdbc.update("""
                    INSERT INTO users (id, email, nickname, password_hash) VALUES
                    (7, 'me@example.com', '나', 'unused'), (8, 'you@example.com', '친구', 'unused')
                    """);
            jdbc.update("""
                    INSERT INTO places (id, external_id, name, region, category, address,
                                        latitude, longitude, thumbnail_url)
                    VALUES (12, 'a', '바다', '제주', 'CAFE', '해안로', 33.2, 126.5, 'a.jpg'),
                           (13, 'b', '식당', '제주', 'RESTAURANT', '중앙로', 33.1, 126.6, 'b.jpg'),
                           (14, 'c', '공원', '제주', 'ATTRACTION', '산길', 33.3, 126.7, 'c.jpg')
                    """);
        });
        fixturesInserted = true;
    }

    @AfterEach
    void removeFixtures() {
        if (fixturesInserted) {
            transactions.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM place_bookmarks WHERE user_id IN (7, 8) AND place_id IN (12, 13, 14)");
                jdbc.update("DELETE FROM places WHERE id IN (12, 13, 14)");
                jdbc.update("DELETE FROM users WHERE id IN (7, 8)");
            });
        }
    }

    @Test
    void concurrentSavesBothSucceedAndCreateOnlyOneBookmark() throws Exception {
        var start = new CyclicBarrier(2);
        Callable<PlaceBookmarkResponse> save = () -> {
            start.await(5, TimeUnit.SECONDS);
            return service.createBookmark(7, 12);
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(save);
            var second = executor.submit(save);
            var expected = new PlaceBookmarkResponse(12, true);
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(expected);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(expected);
        }
        assertThat(service.findBookmarkedPlaces(7, 0, 20).totalElements()).isOne();
        assertThat(service.getPlace(7, 12).bookmarked()).isTrue();
        assertThat(service.getPlace(8, 12).bookmarked()).isFalse();
    }

    @Test
    void pagesOnlyMyBookmarksBySavedTimeThenPlaceIdAndPreservesOriginalTimeOnRetry() {
        jdbc.update("""
                INSERT INTO place_bookmarks (user_id, place_id, created_at) VALUES
                (7, 14, '2026-12-10 12:00:00'), (7, 12, '2026-12-11 19:05:00'),
                (7, 13, '2026-12-11 19:05:00'), (8, 14, '2026-12-12 12:00:00')
                """);
        assertThat(service.createBookmark(7, 14).bookmarked()).isTrue();

        var first = service.findBookmarkedPlaces(7, 0, 1);
        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(first.hasNext()).isTrue();
        assertThat(first.items()).extracting(BookmarkedPlaceItem::placeId).containsExactly(13L);
        assertThat(service.findBookmarkedPlaces(7, 1, 1).items().getFirst().placeId()).isEqualTo(12);
        var last = service.findBookmarkedPlaces(7, 2, 1);
        assertThat(last.hasNext()).isFalse();
        assertThat(last.items().getFirst().placeId()).isEqualTo(14);
        assertThat(last.items().getFirst().bookmarkedAt()).isEqualTo(OffsetDateTime.parse("2026-12-10T12:00:00+09:00"));
    }

    @Test
    void repeatedRemovalOnlyChangesTheCurrentUsersSelectedPlace() {
        service.createBookmark(7, 12);
        service.createBookmark(7, 13);
        service.createBookmark(8, 12);

        assertThat(service.deleteBookmark(7, 12).bookmarked()).isFalse();
        assertThat(service.deleteBookmark(7, 12).bookmarked()).isFalse();
        assertThat(service.getPlace(7, 12).bookmarked()).isFalse();
        assertThat(service.getPlace(8, 12).bookmarked()).isTrue();
        assertThat(service.findBookmarkedPlaces(7, 0, 20).items())
                .extracting(BookmarkedPlaceItem::placeId).containsExactly(13L);
    }

    @Test
    void savesSeoulTimeEvenWithUtcDatabaseSession() {
        transactions.executeWithoutResult(status -> {
            String original = jdbc.queryForObject("SELECT @@session.time_zone", String.class);
            jdbc.update("SET SESSION time_zone = '+00:00'");
            try {
                Instant before = Instant.now().truncatedTo(ChronoUnit.SECONDS);
                service.createBookmark(7, 12);
                var saved = service.findBookmarkedPlaces(7, 0, 20).items().getFirst().bookmarkedAt();
                assertThat(saved.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
                assertThat(saved.toInstant()).isBetween(before, Instant.now());
            } finally {
                jdbc.update("SET SESSION time_zone = ?", original);
            }
        });
    }
}
