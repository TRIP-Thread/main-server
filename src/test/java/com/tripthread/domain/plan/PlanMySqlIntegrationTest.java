package com.tripthread.domain.plan;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDate;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "PLAN_IT_DB_URL", matches = "jdbc:mysql://[^/]+/plan_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=plan-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=plan-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
@AutoConfigureMockMvc
class PlanMySqlIntegrationTest {

    private static final String PLAN_URL = "/api/v1/trips/{tripId}/plan";
    private static final LocalDate START_DATE = LocalDate.of(2026, 12, 19);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TripService tripService;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("PLAN_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("PLAN_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("PLAN_IT_DB_PASSWORD"));
    }

    @BeforeEach
    void requireDisposableSchema() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("plan_it_[a-z0-9_]+");
    }

    @Test
    void readsEmptyDaysThenReturnsCandidatesAndVisitsInRegistrationAndVisitOrder() throws Exception {
        TripFixture trip = createTrip();
        getPlan(trip.tripId(), trip.owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalDays").value(3))
                .andExpect(jsonPath("$.data.planningVersion").value(0))
                .andExpect(jsonPath("$.data.candidates").isEmpty())
                .andExpect(jsonPath("$.data.days[*].date", contains("2026-12-19", "2026-12-20", "2026-12-21")))
                .andExpect(jsonPath("$.data.days[0].places").isEmpty());

        long secondCandidate = createPlace();
        long firstCandidate = createPlace();
        long secondVisit = createPlace();
        long firstVisit = createPlace();
        addPlace(trip.tripId(), trip.owner(), firstCandidate, null, 0)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("CANDIDATE"))
                .andExpect(jsonPath("$.data.dayNumber").value(nullValue()))
                .andExpect(jsonPath("$.data.visitOrder").value(nullValue()))
                .andExpect(jsonPath("$.data.planningVersion").value(1));
        addPlace(trip.tripId(), trip.owner(), secondCandidate, null, 1).andExpect(status().isCreated());
        addPlace(trip.tripId(), trip.owner(), firstVisit, 2, 2)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DAY"))
                .andExpect(jsonPath("$.data.visitOrder").value(1));
        addPlace(trip.tripId(), trip.owner(), secondVisit, 2, 3)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.visitOrder").value(2))
                .andExpect(jsonPath("$.data.planningVersion").value(4));

        getPlan(trip.tripId(), trip.owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.candidates[0].placeId").value(firstCandidate))
                .andExpect(jsonPath("$.data.candidates[1].placeId").value(secondCandidate))
                .andExpect(jsonPath("$.data.candidates[0].thumbnailUrl").value("https://example.test/place.jpg"))
                .andExpect(jsonPath("$.data.days[0].places").isEmpty())
                .andExpect(jsonPath("$.data.days[1].places[0].placeId").value(firstVisit))
                .andExpect(jsonPath("$.data.days[1].places[1].placeId").value(secondVisit))
                .andExpect(jsonPath("$.data.days[2].places").isEmpty())
                .andExpect(jsonPath("$.data.planningVersion").value(4));
    }

    @Test
    void rejectsBadOrConflictingRequestsWithoutSavingAnyChanges() throws Exception {
        TripFixture trip = createTrip();
        long placeId = createPlace();
        addPlace(trip.tripId(), trip.owner(), placeId, null, 0).andExpect(status().isCreated());

        postPlace(trip.tripId(), trip.owner(), """
                {"placeId":%d,"expectedVersion":1}
                """.formatted(placeId)).andExpect(status().isBadRequest());
        postPlace(trip.tripId(), trip.owner(), """
                {"placeId":%d,"dayNumber":1.5,"expectedVersion":1}
                """.formatted(placeId)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        addPlace(trip.tripId(), trip.owner(), placeId, 99, 0)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.details.currentVersion").value(1));
        addPlace(trip.tripId(), trip.owner(), placeId, 4, 1)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PLAN_INVALID_DAY_NUMBER"));
        addPlace(trip.tripId(), trip.owner(), Long.MAX_VALUE, null, 1)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PLACE_NOT_FOUND"));
        addPlace(trip.tripId(), trip.owner(), placeId, 1, 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_PLACE_ALREADY_EXISTS"));

        getPlan(trip.tripId(), trip.owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planningVersion").value(1))
                .andExpect(jsonPath("$.data.candidates.length()").value(1))
                .andExpect(jsonPath("$.data.days[0].places").isEmpty());
    }

    @Test
    void sameVersionConcurrentAddsApplyExactlyOneRegistration() throws Exception {
        TripFixture trip = createTrip();
        Traveler member = createTraveler();
        jdbc.update("INSERT INTO trip_members (trip_id, user_id) VALUES (?, ?)", trip.tripId(), member.userId());
        long firstPlace = createPlace();
        long secondPlace = createPlace();
        var ready = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                ready.await(10, SECONDS);
                return addPlace(trip.tripId(), trip.owner(), firstPlace, 1, 0).andReturn();
            });
            var second = executor.submit(() -> {
                ready.await(10, SECONDS);
                return addPlace(trip.tripId(), member, secondPlace, 1, 0).andReturn();
            });
            List<MvcResult> results = List.of(first.get(20, SECONDS), second.get(20, SECONDS));
            assertThat(results).extracting(result -> result.getResponse().getStatus())
                    .containsExactlyInAnyOrder(201, 409);
            var conflict = results.stream().filter(result -> result.getResponse().getStatus() == 409)
                    .findFirst().orElseThrow();
            String conflictCode = JsonPath.read(conflict.getResponse().getContentAsString(), "$.code");
            Number currentVersion = JsonPath.read(conflict.getResponse().getContentAsString(), "$.details.currentVersion");
            assertThat(conflictCode).isEqualTo("PLAN_VERSION_CONFLICT");
            assertThat(currentVersion.longValue()).isEqualTo(1);
        }

        getPlan(trip.tripId(), trip.owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planningVersion").value(1))
                .andExpect(jsonPath("$.data.days[0].places.length()").value(1))
                .andExpect(jsonPath("$.data.days[0].places[0].visitOrder").value(1));
    }

    @Test
    void protectsBothEndpointsFromNonMembersAndDeletedTrips() throws Exception {
        TripFixture trip = createTrip();
        Traveler outsider = createTraveler();
        long placeId = createPlace();

        getPlan(trip.tripId(), outsider).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TRIP_FORBIDDEN"));
        addPlace(trip.tripId(), outsider, placeId, null, 0).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TRIP_FORBIDDEN"));
        tripService.leaveTrip(trip.tripId(), trip.owner().userId());
        getPlan(trip.tripId(), trip.owner()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRIP_NOT_FOUND"));
        addPlace(trip.tripId(), trip.owner(), placeId, null, 0).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRIP_NOT_FOUND"));
    }

    @Test
    void movesPlacesAcrossDaysAndCandidatesAndRollsBackInvalidMoves() throws Exception {
        TripFixture trip = createTrip();
        long first = createPlace();
        long second = createPlace();
        long third = createPlace();
        addPlace(trip.tripId(), trip.owner(), first, 1, 0).andExpect(status().isCreated());
        addPlace(trip.tripId(), trip.owner(), second, 1, 1).andExpect(status().isCreated());
        addPlace(trip.tripId(), trip.owner(), third, 2, 2).andExpect(status().isCreated());

        movePlace(trip, first, 2, 3).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.visitOrder").value(2))
                .andExpect(jsonPath("$.data.planningVersion").value(4));
        movePlace(trip, third, null, 4).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANDIDATE"));
        movePlace(trip, third, 1, 5).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.visitOrder").value(2));
        movePlace(trip, second, 1, 6).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        movePlace(trip, second, 99, 5).andExpect(status().isConflict())
                .andExpect(jsonPath("$.details.currentVersion").value(6));
        movePlace(trip, second, 4, 6).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PLAN_INVALID_DAY_NUMBER"));
        movePlace(trip, Long.MAX_VALUE, 1, 6).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PLAN_PLACE_NOT_FOUND"));

        getPlan(trip.tripId(), trip.owner()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planningVersion").value(6))
                .andExpect(jsonPath("$.data.days[0].places[0].placeId").value(second))
                .andExpect(jsonPath("$.data.days[0].places[0].visitOrder").value(1))
                .andExpect(jsonPath("$.data.days[0].places[1].placeId").value(third))
                .andExpect(jsonPath("$.data.days[0].places[1].visitOrder").value(2))
                .andExpect(jsonPath("$.data.days[1].places[0].placeId").value(first))
                .andExpect(jsonPath("$.data.days[1].places[0].visitOrder").value(1));
    }

    private ResultActions movePlace(TripFixture trip, long placeId, Integer dayNumber, long version)
            throws Exception {
        return mockMvc.perform(patch(PLAN_URL + "/places/{placeId}", trip.tripId(), placeId)
                .header(HttpHeaders.AUTHORIZATION, trip.owner().authorization())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"dayNumber":%s,"expectedVersion":%d}
                        """.formatted(dayNumber, version)));
    }

    @Test
    void removesDayThenCandidateWhilePreservingSourcePlaceAndSharedMessage() throws Exception {
        TripFixture trip = createTrip();
        long first = createPlace();
        long second = createPlace();
        addPlace(trip.tripId(), trip.owner(), first, 1, 0).andExpect(status().isCreated());
        addPlace(trip.tripId(), trip.owner(), second, 1, 1).andExpect(status().isCreated());
        jdbc.update("""
                INSERT INTO chat_messages (trip_id, sender_user_id, message_type)
                VALUES (?, ?, 'PLACE_SHARE')
                """, trip.tripId(), trip.owner().userId());
        Long messageId = jdbc.queryForObject(
                "SELECT MAX(id) FROM chat_messages WHERE trip_id = ?", Long.class, trip.tripId());
        jdbc.update("INSERT INTO chat_message_places (message_id, trip_id, place_id) VALUES (?, ?, ?)",
                messageId, trip.tripId(), first);

        removePlace(trip, first, 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANDIDATE"))
                .andExpect(jsonPath("$.data.planningVersion").value(3));
        getPlan(trip.tripId(), trip.owner()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.candidates[0].placeId").value(first))
                .andExpect(jsonPath("$.data.days[0].places[0].placeId").value(second))
                .andExpect(jsonPath("$.data.days[0].places[0].visitOrder").value(1));

        removePlace(trip, first, 3).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("UNREGISTERED"))
                .andExpect(jsonPath("$.data.dayNumber").value(nullValue()))
                .andExpect(jsonPath("$.data.visitOrder").value(nullValue()))
                .andExpect(jsonPath("$.data.planningVersion").value(4));
        removePlace(trip, first, 4).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PLAN_PLACE_NOT_FOUND"));
        getPlan(trip.tripId(), trip.owner()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planningVersion").value(4))
                .andExpect(jsonPath("$.data.candidates").isEmpty());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM places WHERE id = ?", Long.class, first)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM chat_messages WHERE id = ?", Long.class, messageId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM chat_message_places WHERE message_id = ?", Long.class, messageId)).isEqualTo(1);
    }

    private ResultActions removePlace(TripFixture trip, long placeId, long version) throws Exception {
        return mockMvc.perform(post(PLAN_URL + "/places/{placeId}/remove", trip.tripId(), placeId)
                .header(HttpHeaders.AUTHORIZATION, trip.owner().authorization())
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":" + version + "}"));
    }

    private TripFixture createTrip() {
        Traveler owner = createTraveler();
        Long tripId = tripService.createTrip(
                owner.userId(), new CreateTripRequest("Plan integration", START_DATE, START_DATE.plusDays(2))
        ).tripId();
        return new TripFixture(tripId, owner);
    }

    private Traveler createTraveler() {
        String id = UUID.randomUUID().toString();
        String email = id + "@example.test";
        jdbc.update("INSERT INTO users (email, password_hash, nickname) VALUES (?, 'fixture', ?)", email, id);
        Long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
        return new Traveler(userId, "Bearer " + jwtTokenProvider.createAccessToken(userId, email, UserRole.USER));
    }

    private long createPlace() {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO places (external_id, name, region, category, address, latitude, longitude, thumbnail_url)
                VALUES (?, 'integration place', 'Jeju', 'CAFE', 'Jeju', 33.25, 126.50, 'https://example.test/place.jpg')
                """, id);
        return jdbc.queryForObject("SELECT id FROM places WHERE external_id = ?", Long.class, id);
    }

    private ResultActions getPlan(long tripId, Traveler traveler) throws Exception {
        return mockMvc.perform(get(PLAN_URL, tripId).header(HttpHeaders.AUTHORIZATION, traveler.authorization()));
    }

    private ResultActions addPlace(long tripId, Traveler traveler, long placeId, Integer dayNumber, long expectedVersion)
            throws Exception {
        return postPlace(tripId, traveler, """
                {"placeId":%d,"dayNumber":%s,"expectedVersion":%d}
                """.formatted(placeId, dayNumber, expectedVersion));
    }

    private ResultActions postPlace(long tripId, Traveler traveler, String body) throws Exception {
        return mockMvc.perform(post(PLAN_URL + "/places", tripId)
                .header(HttpHeaders.AUTHORIZATION, traveler.authorization())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private record Traveler(long userId, String authorization) {
    }

    private record TripFixture(long tripId, Traveler owner) {
    }
}
