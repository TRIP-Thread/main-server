package com.tripthread.domain.ai;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.ai.dto.AiItinerarySnapshot.Placement;
import com.tripthread.domain.ai.dto.request.SaveAiItineraryRequest;
import com.tripthread.domain.ai.dto.response.AiItineraryListResponse.SavedItinerary;
import com.tripthread.domain.ai.enums.AiItineraryStatus;
import com.tripthread.domain.ai.mapper.AiGenerationMapper;
import com.tripthread.domain.ai.service.AiItineraryGenerationService;
import com.tripthread.domain.ai.service.AiItineraryManagementService;
import com.tripthread.domain.ai.service.AiItineraryService;
import com.tripthread.domain.ai.service.ItineraryChat;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.service.UserAccountService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.JwtTokenProvider;
import java.net.SocketTimeoutException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "AI_IT_DB_URL", matches = "jdbc:mysql://[^/]+/ai_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=ai-itinerary-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=ai-itinerary-integration-test",
        "spring.ai.openai.chat.options.model=itinerary-test-model",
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
    @Autowired
    private AiItineraryGenerationService generation;
    @Autowired
    private UserAccountService accounts;
    @Autowired
    private PasswordEncoder passwords;
    @Autowired
    private ObjectMapper json;
    @MockitoBean
    private ItineraryChat chat;
    @MockitoSpyBean
    private AiGenerationMapper generationMapper;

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


    @Test
    void createsDraftInFullRoomAndRegeneratesFromEitherStatusWithoutEditingSources() throws Exception {
        long saved = saveDraft();
        saveDraft();
        saveDraft();
        long included = register(trip);
        long omitted = place();
        jdbc.update("""
                INSERT INTO trip_plan_places (trip_id, place_id, day_number, visit_order, added_by_user_id)
                VALUES (?, ?, 1, 1, ?)
                """, trip, omitted, owner);
        addToItinerary(saved, included, 2, 1);
        var original = service.getItinerary(trip, owner, saved);
        answer(included, () -> {});
        String auth = "Bearer " + tokens.createAccessToken(member, "member@example.test", UserRole.USER);
        String url = "/api/v1/trips/" + trip + "/ai-itineraries";
        mvc.perform(post(url + "/generate").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.days[0].places[0].placeId").value(included))
                .andExpect(jsonPath("$.data.days[0].places[0].name").value("cafe"))
                .andExpect(jsonPath("$.data.days[1].places").isEmpty())
                .andExpect(jsonPath("$.data.omittedPlaces[0].placeId").value(omitted))
                .andExpect(jsonPath("$.data.createdAt", endsWith("+09:00")));
        long draft = jdbc.queryForObject("SELECT id FROM ai_itineraries WHERE trip_id=? AND status='DRAFT'",
                Long.class, trip);
        var before = service.getItinerary(trip, member, draft);
        for (long base : List.of(saved, draft)) {
            mvc.perform(post(url + "/" + base + "/regenerate").header(HttpHeaders.AUTHORIZATION, auth)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"userPrompt\":\"해변 먼저\"}"))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.data.baseItineraryId").value(base))
                    .andExpect(jsonPath("$.data.status").value("DRAFT"))
                    .andExpect(jsonPath("$.data.userPrompt").value("해변 먼저"));
        }
        assertThat(service.getItinerary(trip, member, saved)).isEqualTo(original);
        assertThat(service.getItinerary(trip, owner, draft)).isEqualTo(before);
        assertThat(trips.requireActiveMember(trip, member).getPlanningVersion()).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM ai_call_logs WHERE trip_id=? AND user_id=? AND status='SUCCEEDED'
                  AND model_name='itinerary-test-model'
                  AND duration_ms IS NOT NULL AND finished_at >= created_at
                  AND ABS(TIMESTAMPDIFF(SECOND, created_at, UTC_TIMESTAMP() + INTERVAL 9 HOUR)) < 60
                """, Integer.class, trip, member)).isEqualTo(3);
    }

    @Test
    void rejectsInvalidRequestsBeforeReservingACall() {
        long other = createTrip();
        long otherDraft = draft(other);
        assertGenerationError(other, member, null, ErrorCode.TRIP_FORBIDDEN);
        assertGenerationError(trip, owner, otherDraft, ErrorCode.AI_ITINERARY_NOT_FOUND);
        assertGenerationError(trip, owner, null, ErrorCode.AI_NO_REGISTERED_PLACES);
        assertThat(logCount(trip, "RUNNING")).isZero();
        verifyNoInteractions(chat);
    }

    @Test
    void excludesRemovedPlacesAndOriginalPromptFromRegenerationTools() {
        long base = draft(trip);
        long kept = register(trip);
        long removed = place();
        addToItinerary(base, removed, 1, 1);
        addToItinerary(base, kept, 2, 1);
        answer(kept, () -> {});
        generation.generate(trip, member, base, "카페 먼저");
        var prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(chat, times(4)).call(prompts.capture());
        var tool = (ToolResponseMessage) prompts.getAllValues().get(1).getLastUserOrToolResponseMessage();
        var schedule = json.readTree(tool.getResponses().getFirst().responseData());
        assertThat(schedule.path("base").size()).isOne();
        assertThat(schedule.at("/base/0/placeId").asLong()).isEqualTo(kept);
        assertThat(schedule.at("/base/0/dayNumber").asInt()).isEqualTo(2);
        assertThat(schedule.toString()).doesNotContain(service.getItinerary(trip, member, base).userPrompt());
    }

    @Test
    void simultaneousGenerateAndRegenerateReserveExactlyOneCall() throws Exception {
        long base = draft(trip);
        var barrier = new CyclicBarrier(2);
        var rejected = new CompletableFuture<Void>();
        answer(register(trip), () -> rejected.orTimeout(8, SECONDS).join());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> raceGeneration(owner, null, barrier, rejected));
            var b = executor.submit(() -> raceGeneration(member, base, barrier, rejected));
            assertThat(a.get(12, SECONDS)).isNotEqualTo(b.get(12, SECONDS));
        }
        assertThat(logCount(trip, "SUCCEEDED")).isOne();
        verify(chat, times(4)).call(any());
    }

    private boolean raceGeneration(long userId, Long base, CyclicBarrier barrier, CompletableFuture<Void> rejected)
            throws Exception {
        barrier.await(5, SECONDS);
        try {
            generation.generate(trip, userId, base, "가까운 순서");
            return true;
        } catch (BusinessException ex) {
            rejected.complete(null);
            assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_CONCURRENT_GENERATION);
            return false;
        }
    }

    @Test
    void withdrawalCanFinishDuringGenerationAndPreventsSaving() throws Exception {
        long included = register(trip);
        jdbc.update("UPDATE users SET password_hash=? WHERE id=?", passwords.encode("test password"), member);
        var entered = new CompletableFuture<Void>();
        var withdrawn = new CompletableFuture<Void>();
        answer(included, () -> {
            entered.complete(null);
            withdrawn.orTimeout(10, SECONDS).join();
        });
        try (var executor = Executors.newSingleThreadExecutor()) {
            var request = executor.submit(() -> assertGenerationError(trip, member, null, ErrorCode.TRIP_FORBIDDEN));
            entered.get(5, SECONDS);
            accounts.withdraw(member, "test password");
            withdrawn.complete(null);
            request.get(5, SECONDS);
        }
        assertThat(logCount(trip, "FAILED")).isOne();
        assertNoResult(included);
    }

    @Test
    void withdrawnAccountCannotStartWithAStaleMembership() {
        register(trip);
        jdbc.update("UPDATE users SET deleted_at = NOW() WHERE id=?", member);
        assertGenerationError(trip, member, null, ErrorCode.COMMON_UNAUTHORIZED);
        assertThat(logCount(trip, "RUNNING")).isZero();
        verifyNoInteractions(chat);
    }

    @Test
    void committedRunningBlocksRegenerationUntilTheModelReturns() throws Exception {
        long base = draft(trip);
        long included = register(trip);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        answer(included, () -> {
            entered.countDown();
            try {
                assertThat(release.await(10, SECONDS)).isTrue();
            } catch (InterruptedException ex) {
                throw new IllegalStateException(ex);
            }
        });
        try (var executor = Executors.newSingleThreadExecutor()) {
            var result = executor.submit(() -> generation.generate(trip, owner, null, null));
            try {
                assertThat(entered.await(5, SECONDS)).isTrue();
                assertThat(logCount(trip, "RUNNING")).isOne();
                assertGenerationError(trip, member, base, ErrorCode.AI_CONCURRENT_GENERATION);
            } finally {
                release.countDown();
            }
            assertThat(result.get(5, SECONDS).placeCount()).isOne();
        }
    }

    @Test
    void onlyOneRoomGetsLastMinuteSlotForTheSameAccount() throws Exception {
        long other = createTrip();
        long place = register(trip);
        jdbc.update("INSERT INTO trip_plan_places (trip_id, place_id, added_by_user_id) VALUES (?, ?, ?)",
                other, place, owner);
        seedCalls(4, "FAILED", generationMapper.nowInSeoul());
        answer(place, () -> {});
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> tryGenerate(trip, barrier));
            var b = executor.submit(() -> tryGenerate(other, barrier));
            assertThat(a.get(10, SECONDS)).isNotEqualTo(b.get(10, SECONDS));
        }
        assertThat(logCount(trip, "SUCCEEDED") + logCount(other, "SUCCEEDED")).isOne();
    }

    @Test
    void expiresOrphanAndCountsTodayButNotYesterday() {
        long place = register(trip);
        LocalDateTime now = generationMapper.nowInSeoul();
        LocalDateTime midnight = now.toLocalDate().atStartOfDay();
        seedCalls(20, "FAILED", midnight.minusDays(1));
        seedCalls(1, "RUNNING", now.minusSeconds(41));
        answer(place, () -> {});
        generation.generate(trip, owner, null, null);
        assertThat(logCount(trip, "TIMEOUT")).isOne();
        assertThat(logCount(trip, "RUNNING")).isZero();
        seedCalls(19, "FAILED", midnight);
        assertGenerationError(trip, owner, null, ErrorCode.AI_RATE_LIMIT_EXCEEDED);
    }

    @Test
    void minuteLimitCrossesMidnightAndDailyLimitResetsAtMidnight() {
        long included = register(trip);
        LocalDateTime midnight = LocalDate.of(2026, 12, 20).atStartOfDay();
        doReturn(midnight).when(generationMapper).nowInSeoul();
        seedCalls(15, "SUCCEEDED", midnight.minusHours(2));
        seedCalls(5, "FAILED", midnight.minusSeconds(59));
        assertGenerationError(trip, owner, null, ErrorCode.AI_RATE_LIMIT_EXCEEDED);
        doReturn(midnight.plusSeconds(1)).when(generationMapper).nowInSeoul();
        // 첫 트랜잭션 이후의 성공 갱신은 실제 DB 현재 시각을 사용하므로 모델 호출 경계까지만 확인한다.
        when(chat.call(any(Prompt.class))).thenThrow(new IllegalStateException("mock failure"));
        assertGenerationError(trip, owner, null, ErrorCode.AI_GENERATION_FAILED);
        assertThat(logCount(trip, "FAILED")).isEqualTo(6);
        assertNoResult(included);
    }

    @Test
    void refusesLateCompletionAndRollsBackBothInserts() {
        long included = register(trip);
        answer(included, () -> jdbc.update("""
                UPDATE ai_call_logs SET created_at = UTC_TIMESTAMP() + INTERVAL 9 HOUR - INTERVAL 41 SECOND
                WHERE trip_id=? AND status='RUNNING'
                """, trip));
        assertGenerationError(trip, owner, null, ErrorCode.AI_GENERATION_TIMEOUT);
        assertThat(logCount(trip, "TIMEOUT")).isOne();
        assertNoResult(included);
    }

    @Test
    void failureWritingSuccessLogRollsBackDraftAndVisitsBeforeRecordingFailure() {
        long included = register(trip);
        answer(included, () -> {});
        doThrow(new IllegalStateException("private detail")).when(generationMapper)
                .succeed(anyLong(), anyInt(), anyInt());
        assertGenerationError(trip, owner, null, ErrorCode.AI_GENERATION_FAILED);
        assertThat(logCount(trip, "FAILED")).isOne();
        assertThat(logCount(trip, "SUCCEEDED")).isZero();
        assertNoResult(included);
    }

    @Test
    void modelFailureAndTimeoutAreRecordedWithoutProviderText() {
        long place = register(trip);
        when(chat.call(any(Prompt.class))).thenThrow(new IllegalStateException("secret provider payload"))
                .thenThrow(new RuntimeException(new SocketTimeoutException("secret")));
        assertGenerationError(trip, owner, null, ErrorCode.AI_GENERATION_FAILED);
        assertGenerationError(trip, owner, null, ErrorCode.AI_GENERATION_TIMEOUT);
        assertThat(jdbc.queryForList("SELECT error_message FROM ai_call_logs WHERE trip_id=? ORDER BY id",
                String.class, trip)).containsExactly("AI_GENERATION_FAILED", "AI_GENERATION_TIMEOUT");
        assertThat(logCount(trip, "FAILED")).isOne();
        assertThat(logCount(trip, "TIMEOUT")).isOne();
        assertNoResult(place);
    }

    @Test
    void rejectsInvalidOutputAndPlanChangesBeforeSaving() {
        long place = register(trip);
        answer(place + 1, () -> {});
        assertGenerationError(trip, owner, null, ErrorCode.AI_GENERATION_FAILED);
        answer(place, () -> register(trip));
        assertGenerationError(trip, owner, null, ErrorCode.AI_GENERATION_FAILED);
        answer(place, () -> jdbc.update("UPDATE trips SET end_date = end_date + INTERVAL 1 DAY WHERE id=?", trip));
        assertGenerationError(trip, owner, null, ErrorCode.AI_GENERATION_FAILED);
        assertThat(logCount(trip, "FAILED")).isEqualTo(3);
        assertNoResult(place);
    }

    @Test
    void rechecksMembershipAndBaseAfterModelReturns() {
        long place = register(trip);
        long base = saveDraft();
        answer(place, () -> service.deleteItinerary(trip, owner, base));
        assertGenerationError(trip, member, base, ErrorCode.AI_ITINERARY_NOT_FOUND);
        answer(place, () -> trips.leaveTrip(trip, member));
        assertGenerationError(trip, member, null, ErrorCode.TRIP_FORBIDDEN);
        assertThat(logCount(trip, "FAILED")).isEqualTo(2);
        assertNoResult(place);
    }

    private void answer(long place, Runnable beforeResult) {
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            Prompt prompt = invocation.getArgument(0);
            var callbacks = ((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks();
            if (callbacks != null && !callbacks.isEmpty()) {
                String name = callbacks.getFirst().getToolDefinition().name();
                var call = new ToolCall("call_" + name, "function", name, "{}");
                var message = AssistantMessage.builder().toolCalls(List.of(call)).build();
                return new ChatResponse(List.of(new Generation(message)));
            }
            if (prompt.getInstructions().getFirst().getText().contains("제약조건을 추출")) {
                return new ChatResponse(List.of(new Generation(new AssistantMessage("{\"rules\":[]}"))));
            }
            beforeResult.run();
            String output = """
                    {"title":"제주","summaryReason":"가까운 곳","visits":[
                    {"placeId":%d,"dayNumber":1,"visitOrder":1,"reason":"첫 방문"}]}
                    """.formatted(place);
            return new ChatResponse(List.of(new Generation(new AssistantMessage(output))));
        }).when(chat).call(any(Prompt.class));
    }

    private boolean tryGenerate(long room, CyclicBarrier barrier) throws Exception {
        barrier.await(5, SECONDS);
        try {
            generation.generate(room, owner, null, null);
            return true;
        } catch (BusinessException ex) {
            assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_RATE_LIMIT_EXCEEDED);
            return false;
        }
    }

    private void assertGenerationError(long room, long user, Long base, ErrorCode code) {
        assertThatThrownBy(() -> generation.generate(room, user, base, "private prompt"))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }

    private void assertNoResult(long place) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_itineraries WHERE trip_id=?", Integer.class, trip))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_itinerary_places WHERE place_id=?", Integer.class, place))
                .isZero();
    }

    private long register(long room) {
        long place = place();
        jdbc.update("INSERT INTO trip_plan_places (trip_id, place_id, added_by_user_id) VALUES (?, ?, ?)",
                room, place, owner);
        return place;
    }

    private int logCount(long room, String status) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ai_call_logs WHERE trip_id=? AND status=?",
                Integer.class, room, status);
    }

    private void seedCalls(int count, String status, LocalDateTime createdAt) {
        for (int i = 0; i < count; i++) {
            jdbc.update("""
                    INSERT INTO ai_call_logs (user_id, trip_id, call_type, status, created_at)
                    VALUES (?, ?, 'ITINERARY_GENERATE', ?, ?)
                    """, owner, trip, status, createdAt);
        }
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
