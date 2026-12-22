package com.tripthread.domain.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.service.ChatService;
import com.tripthread.domain.invitation.service.InvitationService;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.service.TripChatService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

abstract class ChatMySqlTestSupport {
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected MockMvc mvc;
    @Autowired protected ChatService chat;
    @Autowired protected TripService trips;
    @Autowired protected TripChatService memberships;
    @Autowired protected InvitationService invitations;
    @Autowired protected JwtTokenProvider tokens;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("CHAT_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("CHAT_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("CHAT_IT_DB_PASSWORD"));
    }

    @BeforeEach
    void verifyIsolatedSchema() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("chat_it_[a-z0-9_]+");
    }

    protected User user() {
        String unique = UUID.randomUUID().toString();
        String email = unique + "@example.test";
        jdbc.update("INSERT INTO users(email,password_hash,nickname) VALUES (?, 'fixture', ?)", email, unique);
        Long id = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
        return new User(id, tokens.createAccessToken(id, email, UserRole.USER));
    }

    protected long trip(User owner) {
        LocalDate day = LocalDate.of(2026, 12, 21);
        return trips.createTrip(owner.id(), new CreateTripRequest("chat integration", day, day.plusDays(2))).tripId();
    }

    protected void join(long tripId, User inviter, User invitee) {
        var invitation = invitations.sendInvitation(tripId, inviter.id(), invitee.id());
        invitations.acceptInvitation(invitation.invitationId(), invitee.id());
    }

    protected ChatMessage text(long tripId, User user, String text) {
        return chat.sendText(tripId, user.id(), memberships.getMembership(tripId, user.id()), text);
    }

    protected long sharingPlace() {
        String unique = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO places(external_id, name, region, category, address, latitude, longitude, thumbnail_url)
                VALUES (?, 'shared place', 'Jeju', 'CAFE', 'Jeju', 33.2500001, 126.5000002, 'https://example.test/place.jpg')
                """, unique);
        return jdbc.queryForObject("SELECT id FROM places WHERE external_id = ?", Long.class, unique);
    }

    protected long sharingPost(User author, boolean aiGenerated, java.util.List<Long> placeIds) {
        String content = "post-" + UUID.randomUUID();
        Long authorId = author == null ? null : author.id();
        jdbc.update("INSERT INTO posts(author_id, content, is_ai_generated, place_mode) VALUES (?, ?, ?, ?)",
                authorId, content, aiGenerated, placeIds.size() > 1 ? "MULTI" : "SINGLE");
        long postId = jdbc.queryForObject("SELECT id FROM posts WHERE content = ?", Long.class, content);
        int order = 1;
        for (Long placeId : placeIds) {
            jdbc.update("INSERT INTO post_images(post_id, place_id, image_url, sort_order) VALUES (?, ?, ?, ?)",
                    postId, placeId, "https://example.test/post/" + order + ".jpg", order);
            order++;
        }
        return postId;
    }

    protected record User(long id, String token) {
        String auth() {
            return "Bearer " + token;
        }
    }
}
