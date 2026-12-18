package com.tripthread.domain.trip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDateTime;
import java.util.UUID;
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
import org.springframework.test.web.servlet.ResultActions;

@Tag("integration")
@EnabledIfEnvironmentVariable(
        named = "TRIP_LIST_IT_DB_URL",
        matches = "jdbc:mysql://[^/]+/trip_list_it_[a-z0-9_]+(\\?.*)?"
)
@SpringBootTest(properties = {
        "app.jwt.secret=trip-list-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=trip-list-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
@AutoConfigureMockMvc
class TripListMySqlIntegrationTest {

    // Use one millisecond for every message to verify that visibility comes from the message ID.
    private static final LocalDateTime MESSAGE_TIME = LocalDateTime.parse("2026-12-18T10:00:00.123");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("TRIP_LIST_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("TRIP_LIST_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("TRIP_LIST_IT_DB_PASSWORD"));
    }

    @Test
    void listFollowsMembershipAndExcludesMessagesFromBeforeEachAcceptance() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("trip_list_it_[a-z0-9_]+");
        TestUser inviter = createUser();
        TestUser invitee = createUser();
        long tripId = createTrip(inviter);
        addMessage(tripId, inviter, "first invitation history");
        long firstInvitation = invite(tripId, inviter, invitee);

        tripList(invitee).andExpect(jsonPath("$.data.items").isEmpty());
        accept(firstInvitation, invitee);
        assertTripWithNoMessages(tripList(invitee), tripId);

        addMessage(tripId, inviter, "first membership message");
        tripList(invitee)
                .andExpect(jsonPath("$.data.items[0].lastMessage.preview").value("first membership message"))
                .andExpect(jsonPath("$.data.items[0].unreadCount").value(1));

        mockMvc.perform(delete("/api/v1/trips/{tripId}/members/me", tripId)
                        .header(HttpHeaders.AUTHORIZATION, invitee.authorization()))
                .andExpect(status().isOk());
        tripList(invitee).andExpect(jsonPath("$.data.items").isEmpty());

        addMessage(tripId, inviter, "while the member was away");
        accept(invite(tripId, inviter, invitee), invitee);
        assertTripWithNoMessages(tripList(invitee), tripId);

        addMessage(tripId, inviter, "after rejoining");
        tripList(invitee)
                .andExpect(jsonPath("$.data.items[0].lastMessage.preview").value("after rejoining"))
                .andExpect(jsonPath("$.data.items[0].unreadCount").value(1));
    }

    private TestUser createUser() {
        String uniqueId = UUID.randomUUID().toString();
        String email = uniqueId + "@example.test";
        jdbc.update("INSERT INTO users (email, password_hash, nickname) VALUES (?, 'fixture', ?)", email, uniqueId);
        long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
        return new TestUser(userId, "Bearer " + jwtTokenProvider.createAccessToken(userId, email, UserRole.USER));
    }

    private long createTrip(TestUser creator) throws Exception {
        ResultActions response = mockMvc.perform(post("/api/v1/trips")
                        .header(HttpHeaders.AUTHORIZATION, creator.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Trip list integration","startDate":"2026-12-18","endDate":"2026-12-19"}
                                """))
                .andExpect(status().isCreated());
        return responseId(response, "$.data.tripId");
    }

    private long invite(long tripId, TestUser inviter, TestUser invitee) throws Exception {
        ResultActions response = mockMvc.perform(post("/api/v1/trips/{tripId}/invitations", tripId)
                        .header(HttpHeaders.AUTHORIZATION, inviter.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inviteeUserId\":%d}".formatted(invitee.userId())))
                .andExpect(status().isCreated());
        return responseId(response, "$.data.invitationId");
    }

    private void accept(long invitationId, TestUser invitee) throws Exception {
        mockMvc.perform(post("/api/v1/invitations/{invitationId}/accept", invitationId)
                        .header(HttpHeaders.AUTHORIZATION, invitee.authorization()))
                .andExpect(status().isOk());
    }

    private void addMessage(long tripId, TestUser sender, String content) {
        jdbc.update("""
                INSERT INTO chat_messages (trip_id, sender_user_id, message_type, content, created_at)
                VALUES (?, ?, 'TEXT', ?, ?)
                """, tripId, sender.userId(), content, MESSAGE_TIME);
    }

    private ResultActions tripList(TestUser user) throws Exception {
        return mockMvc.perform(get("/api/v1/trips").header(HttpHeaders.AUTHORIZATION, user.authorization()))
                .andExpect(status().isOk());
    }

    private static void assertTripWithNoMessages(ResultActions response, long tripId) throws Exception {
        response.andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].tripId").value(tripId))
                .andExpect(jsonPath("$.data.items[0].lastMessage").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0].unreadCount").value(0));
    }

    private static long responseId(ResultActions response, String path) throws Exception {
        Number id = JsonPath.read(response.andReturn().getResponse().getContentAsString(), path);
        return id.longValue();
    }

    private record TestUser(long userId, String authorization) {
    }
}
