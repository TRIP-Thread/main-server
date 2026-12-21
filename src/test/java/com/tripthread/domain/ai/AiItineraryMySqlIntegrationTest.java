package com.tripthread.domain.ai;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.ai.dto.AiItinerarySnapshot.Placement;
import com.tripthread.domain.ai.dto.request.SaveAiItineraryRequest;
import com.tripthread.domain.ai.dto.response.AiItineraryListResponse.SavedItinerary;
import com.tripthread.domain.ai.enums.AiItineraryStatus;
import com.tripthread.domain.ai.service.AiItineraryManagementService;
import com.tripthread.domain.ai.service.AiItineraryService;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "AI_IT_DB_URL", matches = "jdbc:mysql://[^/]+/ai_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=ai-itinerary-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=ai-itinerary-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
@AutoConfigureMockMvc
class AiItineraryMySqlIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TripService trips;
    @Autowired
    private AiItineraryManagementService service;
    @Autowired
    private AiItineraryService snapshots;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private JwtTokenProvider tokens;

    private long owner;
    private long member;
    private long trip;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("AI_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("AI_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("AI_IT_DB_PASSWORD", ""));
    }

    @BeforeEach
    void setUp() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("ai_it_[a-z0-9_]+");
        owner = user();
        member = user();
        trip = createTrip();
        jdbc.update("INSERT INTO trip_members (trip_id, user_id) VALUES (?, ?)", trip, member);
    }

    @Test
    void readsOriginalPlacesInVisitOrderAndComparesCurrentCandidatesAndDays() throws Exception {
        long id = draft(trip);
        long first = place();
        long second = place();
        long third = place();
        long candidate = place();
        long visit = place();
        addToItinerary(id, third, 3, 1);
        addToItinerary(id, second, 1, 2);
        addToItinerary(id, first, 1, 1);
        jdbc.update("""
                INSERT INTO trip_plan_places (trip_id, place_id, day_number, visit_order, added_by_user_id)
                VALUES (?, ?, NULL, NULL, ?), (?, ?, 1, 1, ?), (?, ?, 1, 2, ?)
                """, trip, candidate, owner, trip, first, owner, trip, visit, owner);

        String auth = "Bearer " + tokens.createAccessToken(member, "member@example.test", UserRole.USER);
        String url = "/api/v1/trips/" + trip + "/ai-itineraries/" + id;
        mvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.currentTripDays").value(2))
                .andExpect(jsonPath("$.data.periodMismatch").value(true))
                .andExpect(jsonPath("$.data.placeCount").value(3))
                .andExpect(jsonPath("$.data.days[*].dayNumber", contains(1, 2, 3)))
                .andExpect(jsonPath("$.data.days[0].places[0].placeId").value(first))
                .andExpect(jsonPath("$.data.days[0].places[1].placeId").value(second))
                .andExpect(jsonPath("$.data.days[0].places[1].visitOrder").value(2))
                .andExpect(jsonPath("$.data.days[1].places").isEmpty())
                .andExpect(jsonPath("$.data.days[2].places[0].category").value("CAFE"))
                .andExpect(jsonPath("$.data.days[2].places[0].latitude").value(33.25))
                .andExpect(jsonPath("$.data.days[2].places[0].longitude").value(126.5))
                .andExpect(jsonPath("$.data.days[2].places[0].thumbnailUrl").value("https://example.test/p.jpg"))
                .andExpect(jsonPath("$.data.days[2].places[0].reason").value("reason"))
                .andExpect(jsonPath("$.data.omittedPlaces.length()").value(2))
                .andExpect(jsonPath("$.data.omittedPlaces[0].placeId").value(candidate))
                .andExpect(jsonPath("$.data.omittedPlaces[1].placeId").value(visit));
        var before = snapshots.getItinerarySnapshot(trip, id);
        assertThat(before.status()).isEqualTo(AiItineraryStatus.DRAFT);
        assertThat(before.places()).containsExactly(
                new Placement(1, 1, first), new Placement(1, 2, second), new Placement(3, 1, third));
        mvc.perform(post(url + "/save").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SAVED"))
                .andExpect(jsonPath("$.data.savedAt", endsWith("+09:00")))
                .andExpect(jsonPath("$.data.days[2].places[0].placeId").value(third));
        var after = snapshots.getItinerarySnapshot(trip, id);
        assertThat(after.status()).isEqualTo(AiItineraryStatus.SAVED);
        assertThat(after.places()).isEqualTo(before.places());
        assertThat(service.getSavedItineraries(trip, member).items().getFirst().placeCount()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"+00:00", "+09:00"})
    @Transactional
    void savedAtRepresentsTheSaveInstantInSeoulRegardlessOfSessionTimeZone(String timeZone) {
        long id = draft(trip);
        String original = jdbc.queryForObject("SELECT @@session.time_zone", String.class);
        jdbc.update("SET SESSION time_zone = ?", timeZone);
        try {
            long before = jdbc.queryForObject("SELECT UNIX_TIMESTAMP()", Long.class);
            var savedAt = service.saveItinerary(trip, member, id, null).savedAt();
            long after = jdbc.queryForObject("SELECT UNIX_TIMESTAMP()", Long.class);

            assertThat(savedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
            assertThat(savedAt.toEpochSecond()).isBetween(before, after);
            assertThat(service.getSavedItineraries(trip, owner).items().getFirst().savedAt()).isEqualTo(savedAt);
        } finally {
            jdbc.update("SET SESSION time_zone = ?", original);
        }
    }

    @Test
    void fullRoomAllowsIdempotentSaveAndTitleOnlyChangeWithoutReorderingOrChangingSaver() {
        long first = saveDraft();
        long second = saveDraft();
        long third = saveDraft();
        draft(trip);
        jdbc.update("""
                UPDATE ai_itineraries SET saved_at = IF(id = ?, '2026-01-02 10:00:00', '2026-01-01 10:00:00')
                WHERE trip_id = ? AND status = 'SAVED'
                """, first, trip);
        var unchanged = service.saveItinerary(trip, member, second, new SaveAiItineraryRequest("  "));
        assertThat(unchanged.title()).isEqualTo("original");
        var renamed = service.saveItinerary(trip, member, second, new SaveAiItineraryRequest("new title"));
        assertThat(renamed.title()).isEqualTo("new title");
        assertThat(renamed.savedAt()).isEqualTo(unchanged.savedAt());
        var list = service.getSavedItineraries(trip, member);
        assertThat(list.savedCount()).isEqualTo(3);
        assertThat(list.currentTripDays()).isEqualTo(2);
        assertThat(list.items()).extracting(SavedItinerary::aiItineraryId).containsExactly(first, third, second);
        assertThat(list.items().getLast().savedByNickname()).isEqualTo(
                jdbc.queryForObject("SELECT nickname FROM users WHERE id = ?", String.class, owner));
        assertThat(list.items().getLast().periodMismatch()).isTrue();
        jdbc.update("UPDATE users SET deleted_at = NOW() WHERE id = ?", owner);
        assertThat(service.getSavedItineraries(trip, member).items().getLast().savedByNickname())
                .isEqualTo("탈퇴한 사용자");
    }

    @Test
    void onlyOneConcurrentSaveGetsTheLastSlotAndLoserCanRetryAfterDeletion() throws Exception {
        long existing = saveDraft();
        saveDraft();
        long a = draft(trip);
        long b = draft(trip);
        var barrier = new CyclicBarrier(2);
        long winner;
        long rejected;
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(() -> trySave(barrier, owner, a));
            var right = executor.submit(() -> trySave(barrier, member, b));
            boolean leftWon = left.get(15, SECONDS);
            assertThat(right.get(15, SECONDS)).isNotEqualTo(leftWon);
            winner = leftWon ? a : b;
            rejected = leftWon ? b : a;
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_itineraries WHERE trip_id = ? AND status = 'SAVED'",
                Integer.class, trip)).isEqualTo(3);
        var saved = service.getItinerary(trip, owner, winner);
        assertThat(saved.status()).isEqualTo(AiItineraryStatus.SAVED);
        assertThat(saved.title()).isEqualTo("winner");
        var draft = service.getItinerary(trip, owner, rejected);
        assertThat(draft.status()).isEqualTo(AiItineraryStatus.DRAFT);
        assertThat(draft.title()).isEqualTo("original");
        assertThat(draft.savedAt()).isNull();
        service.deleteItinerary(trip, member, existing);
        assertThat(service.saveItinerary(trip, member, rejected, null).status()).isEqualTo(AiItineraryStatus.SAVED);
    }

    @Test
    void deleteOnlySavedCascadesPlacesAndClearsBaseWithoutChangingPlanOrOtherSavedItineraries() {
        long id = saveDraft();
        long other = saveDraft();
        long child = draft(trip);
        long place = place();
        addToItinerary(id, place, 1, 1);
        jdbc.update("UPDATE ai_itineraries SET base_itinerary_id = ? WHERE id = ?", id, child);
        jdbc.update("""
                INSERT INTO trip_plan_places (trip_id, place_id, day_number, visit_order, added_by_user_id)
                VALUES (?, ?, 1, 1, ?)
                """, trip, place, owner);
        assertMissing(() -> service.deleteItinerary(trip, member, child));
        assertThat(service.getItinerary(trip, member, child).baseItineraryId()).isEqualTo(id);
        service.deleteItinerary(trip, member, id);
        assertMissing(() -> service.deleteItinerary(trip, member, id));
        assertThat(service.getItinerary(trip, member, child).baseItineraryId()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_itinerary_places WHERE ai_itinerary_id = ?",
                Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT place_id FROM trip_plan_places WHERE trip_id = ?", Long.class, trip))
                .isEqualTo(place);
        assertThat(trips.requireActiveMember(trip, member).getPlanningVersion()).isZero();
        assertThat(service.getSavedItineraries(trip, member).items())
                .extracting(SavedItinerary::aiItineraryId).containsExactly(other);
    }

    @Test
    void isolatesRoomsAndRejectsNonMembers() {
        long other = createTrip();
        long id = draft(other);
        service.saveItinerary(other, owner, id, null);
        assertThat(service.getSavedItineraries(trip, owner).items()).isEmpty();
        assertMissing(() -> service.getItinerary(trip, owner, id));
        assertMissing(() -> service.saveItinerary(trip, owner, id, new SaveAiItineraryRequest("wrong")));
        assertMissing(() -> service.deleteItinerary(trip, owner, id));
        assertMissing(() -> snapshots.getItinerarySnapshot(trip, id));
        assertThat(service.getItinerary(other, owner, id).title()).isEqualTo("original");
        assertThatThrownBy(() -> service.saveItinerary(other, member, id, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.TRIP_FORBIDDEN));
    }

    private void assertMissing(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_ITINERARY_NOT_FOUND));
    }

    private boolean trySave(CyclicBarrier barrier, long user, long id) throws Exception {
        barrier.await(5, SECONDS);
        try {
            service.saveItinerary(trip, user, id, new SaveAiItineraryRequest("winner"));
            return true;
        } catch (BusinessException ex) {
            assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_SAVED_LIMIT_EXCEEDED);
            assertThat(ex.getDetails()).containsEntry("savedCount", 3).containsEntry("maxSaveLimit", 3);
            return false;
        }
    }

    private long createTrip() {
        LocalDate start = LocalDate.of(2026, 12, 20);
        return trips.createTrip(owner, new CreateTripRequest("test", start, start.plusDays(1))).tripId();
    }

    private long user() {
        String key = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO users (email, password_hash, nickname) VALUES (?, 'fixture', ?)",
                key + "@example.test", key);
        return jdbc.queryForObject("SELECT id FROM users WHERE nickname = ?", Long.class, key);
    }

    private long place() {
        String key = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO places (external_id, name, region, category, address, latitude, longitude, thumbnail_url)
                VALUES (?, 'cafe', 'Jeju', 'CAFE', 'Jeju', 33.25, 126.50, 'https://example.test/p.jpg')
                """, key);
        return jdbc.queryForObject("SELECT id FROM places WHERE external_id = ?", Long.class, key);
    }

    private long draft(long tripId) {
        String key = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO ai_itineraries (trip_id, created_by_user_id, title, total_days, user_prompt)
                VALUES (?, ?, 'original', 3, ?)
                """, tripId, owner, key);
        return jdbc.queryForObject("SELECT id FROM ai_itineraries WHERE trip_id = ? AND user_prompt = ?",
                Long.class, tripId, key);
    }

    private long saveDraft() {
        long id = draft(trip);
        service.saveItinerary(trip, owner, id, null);
        return id;
    }

    private void addToItinerary(long id, long place, int day, int order) {
        jdbc.update("""
                INSERT INTO ai_itinerary_places (ai_itinerary_id, place_id, day_number, visit_order, reason)
                VALUES (?, ?, ?, ?, 'reason')
                """, id, place, day, order);
    }
}
