package com.tripthread.domain.trip;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.request.UpdateTripPeriodRequest;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
import org.springframework.transaction.support.TransactionTemplate;

@Tag("integration")
@EnabledIfEnvironmentVariable(
        named = "TRIP_PERIOD_IT_DB_URL",
        matches = "jdbc:mysql://[^/]+/trip_period_it_[a-z0-9_]+(\\?.*)?"
)
@SpringBootTest(properties = {
        "app.jwt.secret=trip-period-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=trip-period-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
@AutoConfigureMockMvc
class TripPeriodMySqlIntegrationTest {

    private static final LocalDate START_DATE = LocalDate.of(2026, 12, 19);
    private static final LocalDate END_DATE = START_DATE.plusDays(2);
    private static final Placement CANDIDATE = new Placement(null, null);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TripService tripService;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private TransactionTemplate transactions;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("TRIP_PERIOD_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("TRIP_PERIOD_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("TRIP_PERIOD_IT_DB_PASSWORD"));
    }

    @BeforeEach
    void requireDisposableSchema() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("trip_period_it_[a-z0-9_]+");
    }

    @Test
    void rejectsYearZeroLeapDayBeforeWritingTripDates() throws Exception {
        TripFixture trip = createTrip();
        LocalDate invalidDate = LocalDate.of(0, 2, 29);
        mockMvc.perform(post("/api/v1/trips")
                        .header(HttpHeaders.AUTHORIZATION, trip.owner().authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Invalid date", "startDate":"0000-02-29", "endDate":"0000-02-29"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trips WHERE created_by_user_id = ?",
                Long.class, trip.owner().userId())).isEqualTo(1);

        updatePeriod(trip.tripId(), trip.owner(), invalidDate, invalidDate, 0)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        assertThat(period(trip.tripId())).isEqualTo(new Period(START_DATE, END_DATE, 0));

        LocalDate validDate = LocalDate.of(1000, 1, 1);
        updatePeriod(trip.tripId(), trip.owner(), validDate, validDate, 0)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planningVersion").value(1));
        assertThat(period(trip.tripId())).isEqualTo(new Period(validDate, validDate, 1));
    }

    @Test
    void shorteningMovesOnlyOutOfRangePlacesAndExtensionKeepsTheirCandidateState() throws Exception {
        TripFixture trip = createTrip();
        long dayOne = addPlace(trip, 1, 1);
        long dayTwo = addPlace(trip, 2, 1);
        long dayTwoSecond = addPlace(trip, 2, 2);
        long dayThree = addPlace(trip, 3, 1);
        long previousCandidate = addPlace(trip, null, null);
        LocalDate shiftedStart = START_DATE.plusDays(1);

        updatePeriod(trip.tripId(), trip.owner(), shiftedStart, END_DATE, 0)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalDays").value(2))
                .andExpect(jsonPath("$.data.planningVersion").value(1));

        assertThat(period(trip.tripId())).isEqualTo(new Period(shiftedStart, END_DATE, 1));
        assertThat(placement(trip.tripId(), dayOne)).isEqualTo(new Placement(1, 1));
        assertThat(placement(trip.tripId(), dayTwo)).isEqualTo(new Placement(2, 1));
        assertThat(placement(trip.tripId(), dayTwoSecond)).isEqualTo(new Placement(2, 2));
        assertThat(placement(trip.tripId(), dayThree)).isEqualTo(CANDIDATE);
        assertThat(placement(trip.tripId(), previousCandidate)).isEqualTo(CANDIDATE);

        updatePeriod(trip.tripId(), trip.owner(), shiftedStart, END_DATE.plusDays(2), 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalDays").value(4))
                .andExpect(jsonPath("$.data.planningVersion").value(2));
        assertThat(placement(trip.tripId(), dayThree)).isEqualTo(CANDIDATE);
    }

    @Test
    void concurrentRequestsWithSameExpectedVersionApplyOneWholeChange() throws Exception {
        TripFixture trip = createTrip();
        Traveler partner = createTraveler();
        jdbc.update("INSERT INTO trip_members (trip_id, user_id) VALUES (?, ?)", trip.tripId(), partner.userId());
        long dayTwo = addPlace(trip, 2, 1);
        long dayThree = addPlace(trip, 3, 1);

        var startTogether = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                startTogether.await(10, SECONDS);
                return updatePeriod(trip.tripId(), trip.owner(), START_DATE, START_DATE, 0).andReturn();
            });
            var second = executor.submit(() -> {
                startTogether.await(10, SECONDS);
                return updatePeriod(trip.tripId(), partner, START_DATE, START_DATE.plusDays(1), 0).andReturn();
            });
            List<MvcResult> results = List.of(first.get(20, SECONDS), second.get(20, SECONDS));

            assertThat(results).extracting(result -> result.getResponse().getStatus())
                    .containsExactlyInAnyOrder(200, 409);
            MvcResult winner = results.stream().filter(result -> result.getResponse().getStatus() == 200)
                    .findFirst().orElseThrow();
            MvcResult conflict = results.stream().filter(result -> result.getResponse().getStatus() == 409)
                    .findFirst().orElseThrow();
            String appliedEndDate = JsonPath.read(winner.getResponse().getContentAsString(), "$.data.endDate");
            LocalDate winningEndDate = LocalDate.parse(appliedEndDate);
            String conflictBody = conflict.getResponse().getContentAsString();
            Number currentVersion = JsonPath.read(conflictBody, "$.details.currentVersion");
            assertThat((String) JsonPath.read(conflictBody, "$.code")).isEqualTo("PLAN_VERSION_CONFLICT");
            assertThat(currentVersion.longValue()).isEqualTo(1);
            assertThat(period(trip.tripId())).isEqualTo(new Period(START_DATE, winningEndDate, 1));
            assertThat(placement(trip.tripId(), dayTwo))
                    .isEqualTo(winningEndDate.equals(START_DATE) ? CANDIDATE : new Placement(2, 1));
            assertThat(placement(trip.tripId(), dayThree)).isEqualTo(CANDIDATE);
        }
    }

    @Test
    void rollingBackTheTransactionRestoresPeriodVersionAndPlaceAssignments() {
        TripFixture trip = createTrip();
        long dayThree = addPlace(trip, 3, 1);

        assertThatThrownBy(() -> transactions.executeWithoutResult(transaction -> {
            tripService.updateTripPeriod(
                    trip.tripId(), trip.owner().userId(), new UpdateTripPeriodRequest(START_DATE, START_DATE, 0L)
            );
            assertThat(period(trip.tripId())).isEqualTo(new Period(START_DATE, START_DATE, 1));
            assertThat(placement(trip.tripId(), dayThree)).isEqualTo(CANDIDATE);
            throw new IllegalStateException("force rollback after period and place changes");
        })).isInstanceOf(IllegalStateException.class).hasMessage("force rollback after period and place changes");

        assertThat(period(trip.tripId())).isEqualTo(new Period(START_DATE, END_DATE, 0));
        assertThat(placement(trip.tripId(), dayThree)).isEqualTo(new Placement(3, 1));
    }

    @Test
    void rejectsNonMembersAndDeletedTrips() throws Exception {
        TripFixture trip = createTrip();
        Traveler outsider = createTraveler();

        updatePeriod(trip.tripId(), outsider, START_DATE, START_DATE, 0)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TRIP_FORBIDDEN"));
        assertThat(period(trip.tripId())).isEqualTo(new Period(START_DATE, END_DATE, 0));

        tripService.leaveTrip(trip.tripId(), trip.owner().userId());
        updatePeriod(trip.tripId(), trip.owner(), START_DATE, START_DATE, 0)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRIP_NOT_FOUND"));
    }

    private TripFixture createTrip() {
        Traveler creator = createTraveler();
        Long tripId = tripService.createTrip(
                creator.userId(), new CreateTripRequest("Trip period integration", START_DATE, END_DATE)
        ).tripId();
        return new TripFixture(tripId, creator);
    }

    private Traveler createTraveler() {
        String uniqueId = UUID.randomUUID().toString();
        String email = uniqueId + "@example.test";
        jdbc.update("INSERT INTO users (email, password_hash, nickname) VALUES (?, 'fixture', ?)", email, uniqueId);
        Long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
        return new Traveler(userId, "Bearer " + jwtTokenProvider.createAccessToken(userId, email, UserRole.USER));
    }

    private long addPlace(TripFixture trip, Integer dayNumber, Integer visitOrder) {
        String externalId = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO places (external_id, name, region, category, address, latitude, longitude, thumbnail_url)
                VALUES (?, 'integration place', 'Jeju', 'CAFE', 'Jeju', 33.25, 126.50, 'https://example.test/place')
                """, externalId);
        Long placeId = jdbc.queryForObject("SELECT id FROM places WHERE external_id = ?", Long.class, externalId);
        jdbc.update("""
                INSERT INTO trip_plan_places (trip_id, place_id, day_number, visit_order, added_by_user_id)
                VALUES (?, ?, ?, ?, ?)
                """, trip.tripId(), placeId, dayNumber, visitOrder, trip.owner().userId());
        return placeId;
    }

    private ResultActions updatePeriod(long tripId, Traveler traveler, LocalDate start, LocalDate end, long version)
            throws Exception {
        return mockMvc.perform(patch("/api/v1/trips/{tripId}/period", tripId)
                .header(HttpHeaders.AUTHORIZATION, traveler.authorization())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"startDate":"%s","endDate":"%s","expectedVersion":%d}
                        """.formatted(start, end, version)));
    }

    private Period period(long tripId) {
        return jdbc.queryForObject("SELECT start_date, end_date, planning_version FROM trips WHERE id = ?",
                (result, index) -> new Period(result.getObject("start_date", LocalDate.class),
                        result.getObject("end_date", LocalDate.class), result.getLong("planning_version")), tripId);
    }

    private Placement placement(long tripId, long placeId) {
        return jdbc.queryForObject("""
                SELECT day_number, visit_order FROM trip_plan_places WHERE trip_id = ? AND place_id = ?
                """, (result, index) -> new Placement(result.getObject("day_number", Integer.class),
                        result.getObject("visit_order", Integer.class)), tripId, placeId);
    }

    private record Traveler(long userId, String authorization) {
    }

    private record TripFixture(long tripId, Traveler owner) {
    }

    private record Period(LocalDate startDate, LocalDate endDate, long version) {
    }

    private record Placement(Integer dayNumber, Integer visitOrder) {
    }
}
