package com.tripthread.domain.plan;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.ai.dto.AiItinerarySnapshot.Placement;
import com.tripthread.domain.ai.enums.AiItineraryStatus;
import com.tripthread.domain.ai.service.AiItineraryService;
import com.tripthread.domain.chat.dto.request.ShareMessageRequest;
import com.tripthread.domain.chat.service.ChatService;
import com.tripthread.domain.chat.service.ChatSharingService;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.plan.dto.request.AddPlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.ApplyAiItineraryRequest;
import com.tripthread.domain.plan.dto.request.RemovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.mapper.PlanScheduleMapper;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.request.UpdateTripPeriodRequest;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "PLAN_IT_DB_URL", matches = "jdbc:mysql://[^/]+/plan_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=plan-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=plan-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
@AutoConfigureMockMvc
class PlanAiApplicationMySqlIntegrationTest {
    private static final LocalDate START = LocalDate.of(2026, 12, 22);
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtTokenProvider tokens;
    @Autowired private TripService trips;
    @Autowired private PlanService plans;
    @Autowired private AiItineraryService ai;
    @Autowired private ChatSharingService sharing;
    @Autowired private ChatService chat;
    @MockitoSpyBean private PlanScheduleMapper mapper;
    @MockitoSpyBean private PlaceService places;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("PLAN_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("PLAN_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("PLAN_IT_DB_PASSWORD", ""));
    }

    @BeforeEach
    void requireIsolatedSchema() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("plan_it_[a-z0-9_]+");
    }

    @ParameterizedTest
    @EnumSource(AiItineraryStatus.class)
    void replacesDaysPreservesCandidatesSourceProvenanceAndSharedReferences(AiItineraryStatus state) throws Exception {
        User owner = user();
        User contributor = user();
        long trip = trip(owner, 3);
        long first = place();
        long second = place();
        long oldDay = place();
        long candidate = place();
        long unregistered = place();
        register(trip, contributor, first, 2, 1);
        register(trip, owner, second, null, null);
        register(trip, owner, oldDay, 3, 1);
        register(trip, owner, candidate, null, null);
        var preserved = registration(trip, first);
        long other = trip(owner, 3);
        register(other, owner, first, 3, 1);
        var otherBefore = rows(other);
        long source = itinerary(trip, owner, state, 2, List.of(
                new Placement(1, 9, second), new Placement(2, 1, unregistered), new Placement(1, 2, first)));
        var sourceBefore = ai.getItinerarySnapshot(trip, source);
        var sourceRow = jdbc.queryForMap("SELECT * FROM ai_itineraries WHERE id = ?", source);
        sharing.share(trip, owner.id(), new ShareMessageRequest("PLACE_SHARE", oldDay, null));
        var referencesBefore = jdbc.queryForList("SELECT * FROM chat_message_places WHERE trip_id = ?", trip);

        JsonNode applied = json.readTree(apply(trip, owner, source, 0).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planningVersion").value(1))
                .andExpect(jsonPath("$.data.days[0].places[0].placeId").value(first))
                .andExpect(jsonPath("$.data.days[0].places[1].placeId").value(second))
                .andExpect(jsonPath("$.data.days[1].places[0].placeId").value(unregistered))
                .andExpect(jsonPath("$.data.days[2].places").isEmpty())
                .andReturn().getResponse().getContentAsString()).get("data");
        assertThat(dayIds(trip, 1)).containsExactly(first, second);
        assertThat(jdbc.queryForList("SELECT visit_order FROM trip_plan_places WHERE trip_id=? AND day_number=1 ORDER BY visit_order",
                Integer.class, trip)).containsExactly(1, 2);
        assertThat(candidates(trip)).containsExactlyInAnyOrder(oldDay, candidate);
        assertThat(rows(trip)).hasSize(5);
        assertThat(registration(trip, first)).containsEntry("id", preserved.get("id"))
                .containsEntry("added_by_user_id", preserved.get("added_by_user_id"))
                .containsEntry("created_at", preserved.get("created_at"));
        assertThat(registration(trip, unregistered)).containsEntry("added_by_user_id", owner.id());
        assertThat(rows(other)).isEqualTo(otherBefore);
        assertThat(ai.getItinerarySnapshot(trip, source)).isEqualTo(sourceBefore);
        assertThat(jdbc.queryForMap("SELECT * FROM ai_itineraries WHERE id = ?", source)).isEqualTo(sourceRow);
        assertThat(jdbc.queryForList("SELECT * FROM chat_message_places WHERE trip_id = ?", trip)).isEqualTo(referencesBefore);
        assertThat(chat.getMessages(trip, owner.id(), null, 30).items().getFirst().places().getFirst()
                .registration().status()).isEqualTo("CANDIDATE");
        assertThat(sharing.getSharedPlaces(trip, owner.id(), 0, 20).items().getFirst().registration().status())
                .isEqualTo("CANDIDATE");
        String reloaded = mvc.perform(get("/api/v1/trips/{trip}/plan", trip)
                        .header(HttpHeaders.AUTHORIZATION, owner.auth())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(reloaded).get("data")).isEqualTo(applied);
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 4})
    void adaptsToCurrentPeriodWithoutDuplicatingExistingOverflowPlaces(int days) throws Exception {
        User owner = user();
        long trip = trip(owner, days);
        long first = place();
        long overflow = place();
        register(trip, owner, overflow, 1, 1);
        long source = itinerary(trip, owner, AiItineraryStatus.DRAFT, 3, List.of(
                new Placement(1, 2, first), new Placement(3, 7, overflow)));
        apply(trip, owner, source, 0).andExpect(status().isOk());
        assertThat(dayIds(trip, 1)).containsExactly(first);
        PlanResponse plan = plans.getPlan(trip, owner.id());
        assertThat(plan.planningVersion()).isEqualTo(1);
        assertThat(plan.days()).hasSize(days);
        if (days == 2) {
            assertThat(candidates(trip)).containsExactly(overflow);
            assertThat(registration(trip, overflow)).containsEntry("day_number", null).containsEntry("visit_order", null);
        } else {
            assertThat(dayIds(trip, 3)).containsExactly(overflow);
            assertThat(plan.days().get(1).places()).isEmpty();
            assertThat(plan.days().getLast().places()).isEmpty();
        }
        assertThat(rows(trip)).hasSize(2);
    }

    @Test
    void reregistersARemovedPlaceAndUsesOneVersionIncreasePerApplication() {
        User owner = user();
        long trip = trip(owner, 2);
        long place = place();
        plans.addPlace(trip, owner.id(), new AddPlanPlaceRequest(place, null, 0L));
        plans.removePlace(trip, owner.id(), place, new RemovePlanPlaceRequest(1L));
        assertThat(rows(trip)).isEmpty();
        long source = itinerary(trip, owner, AiItineraryStatus.SAVED, 2, List.of(new Placement(2, 5, place)));
        assertThat(plans.applyAiItinerary(trip, owner.id(), new ApplyAiItineraryRequest(source, 2L)).planningVersion())
                .isEqualTo(3);
        var applied = rows(trip);
        assertError(() -> plans.applyAiItinerary(trip, owner.id(), new ApplyAiItineraryRequest(source, 2L)),
                ErrorCode.PLAN_VERSION_CONFLICT);
        assertThat(rows(trip)).isEqualTo(applied);
        assertThat(plans.applyAiItinerary(trip, owner.id(), new ApplyAiItineraryRequest(source, 3L)).planningVersion())
                .isEqualTo(4);
        assertThat(dayIds(trip, 2)).containsExactly(place);
        assertThat(rows(trip)).hasSize(1);
    }

    @Test
    void anEmptyRecommendationReturnsAllDaysToCandidates() {
        User owner = user();
        long trip = trip(owner, 2);
        long existing = place();
        register(trip, owner, existing, 2, 1);
        long source = itinerary(trip, owner, AiItineraryStatus.DRAFT, 2, List.of());
        var applied = plans.applyAiItinerary(trip, owner.id(), new ApplyAiItineraryRequest(source, 0L));
        assertThat(applied.planningVersion()).isEqualTo(1);
        assertThat(applied.days()).allSatisfy(day -> assertThat(day.places()).isEmpty());
        assertThat(candidates(trip)).containsExactly(existing);
    }

    @Test
    void rejectsMissingAndOtherRoomSourcesAndChecksVersionBeforeSourceState() throws Exception {
        User owner = user();
        long trip = trip(owner, 3);
        long existing = place();
        plans.addPlace(trip, owner.id(), new AddPlanPlaceRequest(existing, 1L, 0L));
        long other = trip(owner, 3);
        long otherSource = itinerary(other, owner, AiItineraryStatus.DRAFT, 3,
                List.of(new Placement(1, 1, existing)));
        var before = rows(trip);
        apply(trip, owner, Long.MAX_VALUE, 0).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.details.currentVersion").value(1));
        for (long source : List.of(Long.MAX_VALUE, otherSource)) {
            apply(trip, owner, source, 1).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("AI_ITINERARY_NOT_FOUND"));
            assertThat(rows(trip)).isEqualTo(before);
            assertThat(plans.getPlan(trip, owner.id()).planningVersion()).isEqualTo(1);
        }
    }

    @Test
    void protectsApplicationFromUnauthenticatedFormerAndNonMembersAndDeletedRooms() throws Exception {
        User owner = user();
        User outsider = user();
        User former = user();
        long trip = trip(owner, 3);
        jdbc.update("INSERT INTO trip_members(trip_id,user_id) VALUES (?,?)", trip, former.id());
        trips.leaveTrip(trip, former.id());
        long source = itinerary(trip, owner, AiItineraryStatus.DRAFT, 3, List.of(new Placement(1, 1, place())));
        mvc.perform(post("/api/v1/trips/{trip}/plan/apply-ai", trip).contentType(MediaType.APPLICATION_JSON)
                        .content(body(source, 0))).andExpect(status().isUnauthorized());
        for (User denied : List.of(outsider, former)) {
            apply(trip, denied, source, 0).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("TRIP_FORBIDDEN"));
        }
        assertThat(plans.getPlan(trip, owner.id()).planningVersion()).isZero();
        trips.leaveTrip(trip, owner.id());
        apply(trip, owner, source, 0).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRIP_NOT_FOUND"));
        assertThat(rows(trip)).isEmpty();
    }

    @Test
    void reportsMissingPlaceAndRollsBackVersionAndPlacements() throws Exception {
        User owner = user();
        long trip = trip(owner, 2);
        long existing = place();
        register(trip, owner, existing, 1, 1);
        long source = itinerary(trip, owner, AiItineraryStatus.DRAFT, 3, List.of(new Placement(3, 1, existing)));
        var before = rows(trip);
        doReturn(Map.of()).when(places).getPlaceSummaries(List.of(existing));
        apply(trip, owner, source, 0).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PLACE_NOT_FOUND"));
        assertThat(rows(trip)).isEqualTo(before);
        assertThat(plans.getPlan(trip, owner.id()).planningVersion()).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sqlOrResponseFailureRollsBackVersionAndAllPlacementChanges(boolean afterUpsert) {
        User owner = user();
        long trip = trip(owner, 2);
        long existing = place();
        long added = place();
        register(trip, owner, existing, 2, 1);
        long source = itinerary(trip, owner, AiItineraryStatus.DRAFT, 2, List.of(new Placement(1, 1, added)));
        var before = rows(trip);
        var sourceBefore = ai.getItinerarySnapshot(trip, source);
        var failure = new DataIntegrityViolationException("injected application failure");
        if (afterUpsert) {
            doThrow(failure).when(mapper).selectPlaces(trip);
        } else {
            doThrow(failure).when(mapper).upsertPlacements(eq(trip), eq(owner.id()), anyList());
        }
        assertThatThrownBy(() -> plans.applyAiItinerary(trip, owner.id(), new ApplyAiItineraryRequest(source, 0L)))
                .isSameAs(failure);
        assertThat(rows(trip)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT planning_version FROM trips WHERE id=?", Long.class, trip)).isZero();
        assertThat(ai.getItinerarySnapshot(trip, source)).isEqualTo(sourceBefore);
    }

    @Test
    void periodShorteningInvalidatesOldApprovalAndFreshApprovalUsesNewBounds() throws Exception {
        User owner = user();
        long trip = trip(owner, 3);
        long overflow = place();
        long source = itinerary(trip, owner, AiItineraryStatus.DRAFT, 3, List.of(new Placement(3, 1, overflow)));
        trips.updateTripPeriod(trip, owner.id(), new UpdateTripPeriodRequest(START, START.plusDays(1), 0L));
        apply(trip, owner, source, 0).andExpect(status().isConflict())
                .andExpect(jsonPath("$.details.currentVersion").value(1));
        assertThat(rows(trip)).isEmpty();
        apply(trip, owner, source, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalDays").value(2))
                .andExpect(jsonPath("$.data.planningVersion").value(2))
                .andExpect(jsonPath("$.data.candidates[0].placeId").value(overflow));
    }

    @Test
    void twoApplicationsOfTheSameVersionHaveOnlyOneWinner() throws Exception {
        User owner = user();
        long trip = trip(owner, 3);
        long first = place();
        long second = place();
        long a = itinerary(trip, owner, AiItineraryStatus.DRAFT, 3, List.of(new Placement(1, 1, first)));
        long b = itinerary(trip, owner, AiItineraryStatus.SAVED, 3, List.of(new Placement(2, 1, second)));
        List<String> outcomes = race(
                () -> plans.applyAiItinerary(trip, owner.id(), new ApplyAiItineraryRequest(a, 0L)),
                () -> plans.applyAiItinerary(trip, owner.id(), new ApplyAiItineraryRequest(b, 0L)));
        assertThat(outcomes).containsExactlyInAnyOrder("OK", "PLAN_VERSION_CONFLICT");
        assertThat(rows(trip)).hasSize(1);
        assertThat(plans.getPlan(trip, owner.id()).planningVersion()).isEqualTo(1);
        if (outcomes.getFirst().equals("OK")) {
            assertThat(dayIds(trip, 1)).containsExactly(first);
        } else {
            assertThat(dayIds(trip, 2)).containsExactly(second);
        }
    }

    @Test
    void applicationAndPeriodChangeSerializeOnTheSameVersion() throws Exception {
        User owner = user();
        long trip = trip(owner, 3);
        long place = place();
        long source = itinerary(trip, owner, AiItineraryStatus.DRAFT, 3, List.of(new Placement(3, 1, place)));
        List<String> outcomes = race(
                () -> plans.applyAiItinerary(trip, owner.id(), new ApplyAiItineraryRequest(source, 0L)),
                () -> trips.updateTripPeriod(trip, owner.id(), new UpdateTripPeriodRequest(START, START.plusDays(1), 0L)));
        assertThat(outcomes).containsExactlyInAnyOrder("OK", "PLAN_VERSION_CONFLICT");
        PlanResponse finalPlan = plans.getPlan(trip, owner.id());
        assertThat(finalPlan.planningVersion()).isEqualTo(1);
        if (outcomes.getFirst().equals("OK")) {
            assertThat(finalPlan.totalDays()).isEqualTo(3);
            assertThat(dayIds(trip, 3)).containsExactly(place);
        } else {
            assertThat(finalPlan.totalDays()).isEqualTo(2);
            assertThat(rows(trip)).isEmpty();
        }
    }

    private List<String> race(Supplier<?> first, Supplier<?> second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var a = workers.submit(() -> outcome(start, first));
            var b = workers.submit(() -> outcome(start, second));
            start.countDown();
            return List.of(a.get(15, SECONDS), b.get(15, SECONDS));
        }
    }

    private String outcome(CountDownLatch start, Supplier<?> action) throws Exception {
        if (!start.await(5, SECONDS)) {
            throw new IllegalStateException("race did not start");
        }
        try {
            action.get();
            return "OK";
        } catch (BusinessException ex) {
            assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PLAN_VERSION_CONFLICT);
            assertThat(ex.getDetails()).containsEntry("currentVersion", 1L);
            return ex.getErrorCode().name();
        }
    }

    private User user() {
        String unique = UUID.randomUUID().toString();
        String email = unique + "@example.test";
        jdbc.update("INSERT INTO users(email,password_hash,nickname) VALUES (?,'fixture',?)", email, unique);
        long id = jdbc.queryForObject("SELECT id FROM users WHERE email=?", Long.class, email);
        return new User(id, "Bearer " + tokens.createAccessToken(id, email, UserRole.USER));
    }

    private long trip(User owner, int days) {
        return trips.createTrip(owner.id(), new CreateTripRequest("Apply AI", START, START.plusDays(days - 1))).tripId();
    }

    private long place() {
        String external = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO places(external_id,name,region,category,address,latitude,longitude,thumbnail_url)
                VALUES (?,'application place','Jeju','CAFE','Jeju',33.25,126.5,'https://example.test/place.jpg')
                """, external);
        return jdbc.queryForObject("SELECT id FROM places WHERE external_id=?", Long.class, external);
    }

    private long itinerary(long trip, User owner, AiItineraryStatus status, int days, List<Placement> placements) {
        String title = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO ai_itineraries(trip_id,created_by_user_id,status,title,total_days)
                VALUES (?,?,?,?,?)
                """, trip, owner.id(), status.name(), title, days);
        long id = jdbc.queryForObject("SELECT id FROM ai_itineraries WHERE title=?", Long.class, title);
        for (Placement place : placements) {
            jdbc.update("""
                    INSERT INTO ai_itinerary_places(ai_itinerary_id,place_id,day_number,visit_order)
                    VALUES (?,?,?,?)
                    """, id, place.placeId(), place.dayNumber(), place.visitOrder());
        }
        return id;
    }

    private void register(long trip, User user, long place, Integer day, Integer order) {
        jdbc.update("""
                INSERT INTO trip_plan_places(trip_id,place_id,day_number,visit_order,added_by_user_id)
                VALUES (?,?,?,?,?)
                """, trip, place, day, order, user.id());
    }

    private List<Map<String, Object>> rows(long trip) {
        return jdbc.queryForList("SELECT * FROM trip_plan_places WHERE trip_id=? ORDER BY id", trip);
    }

    private Map<String, Object> registration(long trip, long place) {
        return jdbc.queryForMap("SELECT * FROM trip_plan_places WHERE trip_id=? AND place_id=?", trip, place);
    }

    private List<Long> dayIds(long trip, int day) {
        return jdbc.queryForList("SELECT place_id FROM trip_plan_places WHERE trip_id=? AND day_number=? ORDER BY visit_order",
                Long.class, trip, day);
    }

    private List<Long> candidates(long trip) {
        return jdbc.queryForList("SELECT place_id FROM trip_plan_places WHERE trip_id=? AND day_number IS NULL",
                Long.class, trip);
    }

    private ResultActions apply(long trip, User owner, long source, long version) throws Exception {
        return mvc.perform(post("/api/v1/trips/{trip}/plan/apply-ai", trip)
                .header(HttpHeaders.AUTHORIZATION, owner.auth()).contentType(MediaType.APPLICATION_JSON)
                .content(body(source, version)));
    }

    private String body(long source, long version) {
        return "{\"aiItineraryId\":" + source + ",\"expectedVersion\":" + version + "}";
    }

    private void assertError(Runnable action, ErrorCode error) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(error));
    }

    private record User(long id, String auth) {
    }
}