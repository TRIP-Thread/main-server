package com.tripthread.domain.bootstrap;

import static com.tripthread.domain.bootstrap.config.BootstrapProperties.Mode.FULL;
import static com.tripthread.domain.bootstrap.config.BootstrapProperties.Mode.SAMPLE;
import static com.tripthread.domain.bootstrap.config.BootstrapProperties.Target.FEEDS;
import static com.tripthread.domain.bootstrap.config.BootstrapProperties.Target.SUMMARIES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.tripthread.domain.ai.service.AiContentGenerationService;
import com.tripthread.domain.bootstrap.config.BootstrapProperties;
import com.tripthread.domain.bootstrap.config.BootstrapProperties.Options;
import com.tripthread.domain.feed.domain.InitialFeedPlan.Slot;
import com.tripthread.domain.feed.service.InitialFeedService;
import com.tripthread.domain.place.dto.SeedPlace;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.service.PlaceAiSeedService;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "AI_SEED_IT_DB_URL", matches = "jdbc:mysql://[^/]+/place_it_ai_[a-z0-9]+(\\?.*)?")
@ActiveProfiles("bootstrap")
@SpringBootTest(properties = {
        "app.jwt.secret=initial-ai-integration-secret-with-at-least-32-bytes",
        "spring.ai.openai.api-key=integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
class AiSeedMySqlIntegrationTest {
    @MockitoBean TourApiPlaceSeeder disabledRunner;
    @MockitoBean ChatModel chat;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlaceAiSeedService places;
    @Autowired InitialFeedService feeds;
    @Autowired AiContentGenerationService ai;
    @Autowired AiSeedBatch batch;
    @Autowired ObjectMapper json;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("AI_SEED_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("AI_SEED_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("AI_SEED_IT_DB_PASSWORD"));
    }

    private void prepareEmptySchema() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("place_it_ai_[a-z0-9]+");
        String ddl = new ClassPathResource("db/schema.sql").getContentAsString(StandardCharsets.UTF_8);
        for (String table : List.of("users", "trips", "places", "place_ai_summaries", "posts", "post_images", "ai_call_logs")) {
            int start = ddl.indexOf("CREATE TABLE IF NOT EXISTS " + table + " (");
            jdbc.execute(ddl.substring(start, ddl.indexOf(';', start)));
            assertThat(count(table)).as("빈 전용 스키마 필요").isZero();
        }
        for (int id = 1; id <= 46; id++) {
            jdbc.update("""
                    INSERT INTO places(id, external_id, name, region, category, address, latitude, longitude, thumbnail_url)
                    VALUES (?, ?, ?, ?, ?, '주소', 33.2, 126.5, ?)
                    """, id, "external" + id, "장소" + id, id == 46 ? "타지역" : "제주특별자치도 서귀포시",
                    PlaceCategory.values()[(id - 1) % 3].name(), "image" + id);
        }
        jdbc.update("""
                INSERT INTO place_ai_summaries(place_id, summary_text, summary_type, generated_at)
                VALUES (1, '보존', 'REVIEW_ENHANCED', NOW())
                """);
    }

    @Test
    void samplesThenResumesWithoutDuplicatesAndRollsBackFailedImages() throws Exception {
        prepareEmptySchema();
        AtomicInteger requests = new AtomicInteger();
        when(chat.call(any(Prompt.class))).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(count("ai_call_logs WHERE status = 'RUNNING'")).isOne();
            int n = requests.incrementAndGet();
            if (n == 11) {
                throw new RuntimeException(new SocketTimeoutException());
            }
            Prompt prompt = invocation.getArgument(0);
            StringBuilder names = new StringBuilder();
            json.readTree(prompt.getInstructions().getLast().getText())
                    .forEach(node -> names.append(node.get("name").asString()).append(" "));
            String text = n == 12 ? "잘못된 응답" : names + "소개입니다. 서귀포시에 있습니다.";
            return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
        });
        summaries(new Options(SAMPLE, null));
        posts(new Options(SAMPLE, null));
        assertThat(requests.get()).isEqualTo(10);
        assertThat(count("place_ai_summaries")).isOne();
        assertThat(count("posts")).isZero();
        assertThat(count("post_images")).isZero();

        summaries(new Options(FULL, 3));
        assertThat(count("ai_call_logs WHERE status='TIMEOUT'")).isOne();
        assertThat(count("ai_call_logs WHERE status='FAILED'")).isOne();
        assertThat(count("place_ai_summaries")).isEqualTo(2);
        summaries(new Options(FULL, null));
        assertThat(count("place_ai_summaries WHERE summary_type='INITIAL' AND source_post_count=0 "
                + "AND generated_at IS NOT NULL AND model_name IS NOT NULL")).isEqualTo(44);
        assertThat(places.saveInitialSummary(1, "교체", "test")).isFalse();
        assertThat(count("place_ai_summaries WHERE summary_text='보존'")).isOne();

        jdbc.execute("CREATE TRIGGER reject_image BEFORE INSERT ON post_images FOR EACH ROW "
                + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='test failure'");
        try {
            assertThatThrownBy(() -> posts(new Options(FULL, 1))).isInstanceOf(IllegalStateException.class);
            assertThat(count("posts")).isZero();
            assertThat(count("ai_call_logs WHERE status='FAILED' AND call_type='INITIAL_FEED'")).isOne();
        } finally {
            jdbc.execute("DROP TRIGGER reject_image");
        }

        verifyConcurrentInsert(places.findFeedCandidates().getFirst());
        jdbc.update("UPDATE posts SET deleted_at=NOW() WHERE is_ai_generated=TRUE");
        posts(new Options(FULL, 4));
        posts(new Options(FULL, null));
        assertThat(count("posts WHERE author_id IS NULL AND is_ai_generated=TRUE AND place_mode='MULTI'")).isEqualTo(5);
        assertThat(count("posts WHERE place_mode='SINGLE'")).isEqualTo(15);
        assertThat(count("post_images i JOIN places p ON p.id=i.place_id WHERE p.thumbnail_url=i.image_url")).isEqualTo(27);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT place_id) FROM post_images", Integer.class)).isEqualTo(27);
        assertThat(count("(SELECT post_id FROM post_images GROUP BY post_id "
                + "HAVING MIN(sort_order) <> 1 OR MAX(sort_order) <> COUNT(*)) bad")).isZero();
        int before = requests.get();
        summaries(new Options(FULL, null));
        posts(new Options(FULL, null));
        assertThat(requests.get()).isEqualTo(before);
        assertThat(count("ai_call_logs WHERE finished_at IS NOT NULL AND duration_ms IS NOT NULL "
                + "AND trip_id IS NULL AND user_id IS NULL AND status <> 'RUNNING'")).isEqualTo(before);
    }

    private void verifyConcurrentInsert(SeedPlace place) throws Exception {
        var barrier = new CyclicBarrier(2);
        Callable<Boolean> write = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return feeds.saveInitialFeed(Slot.SIGHT, List.of(place), "관광지 소개");
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(write);
            var second = pool.submit(write);
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
    }

    private int count(String from) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + from, Integer.class);
    }

    private void summaries(Options options) {
        var settings = new BootstrapProperties(SUMMARIES, options, null);
        new InitialPlaceSummarySeeder(settings, places, ai, batch).run(null);
    }

    private void posts(Options options) {
        var settings = new BootstrapProperties(FEEDS, null, options);
        new InitialAiFeedSeeder(settings, places, feeds, ai, batch).run(null);
    }
}
