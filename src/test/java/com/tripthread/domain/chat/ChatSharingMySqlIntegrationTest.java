package com.tripthread.domain.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.chat.dto.request.ShareMessageRequest;
import com.tripthread.domain.chat.service.ChatSharingService;
import com.tripthread.domain.feed.service.FeedCommandService;
import com.tripthread.domain.plan.dto.request.AddPlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.MovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.RemovePlanPlaceRequest;
import com.tripthread.domain.plan.service.PlanService;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "CHAT_IT_DB_URL", matches = "jdbc:mysql://[^/]+/chat_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=chat-integration-secret-at-least-32-bytes-long",
        "spring.ai.openai.api-key=chat-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
@AutoConfigureMockMvc
class ChatSharingMySqlIntegrationTest extends ChatMySqlTestSupport {
    @Autowired private ChatSharingService service;
    @Autowired private FeedCommandService feedCommands;
    @Autowired private PlanService plans;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private ObjectMapper json;

    @Test
    void sharesPlaceAndPostWithUniqueReferencesInPhotoOrderAndSupportsAi() throws Exception {
        User owner = user();
        long tripId = trip(owner);
        long first = sharingPlace();
        long second = sharingPlace();
        JsonNode direct = createShare(tripId, owner, placeBody(first));
        assertThat(direct.get("type").stringValue()).isEqualTo("PLACE_SHARE");
        assertThat(direct.get("content").isNull()).isTrue();
        assertThat(direct.get("post").isNull()).isTrue();
        assertThat(direct.get("places").get(0).get("thumbnailUrl").stringValue())
                .isEqualTo("https://example.test/place.jpg");
        assertThat(direct.get("places").get(0).get("registration").get("status").stringValue()).isEqualTo("UNREGISTERED");

        long postId = sharingPost(owner, false, List.of(second, first, second));
        JsonNode post = createShare(tripId, owner, postBody(postId));
        assertThat(post.get("post").get("postId").longValue()).isEqualTo(postId);
        assertThat(post.get("post").get("deleted").booleanValue()).isFalse();
        assertThat(post.get("post").get("thumbnailUrl").stringValue()).isEqualTo("https://example.test/post/1.jpg");
        assertThat(post.get("places").size()).isEqualTo(2);
        assertThat(post.get("places").get(0).get("placeId").longValue()).isEqualTo(second);
        assertThat(post.get("places").get(1).get("placeId").longValue()).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_message_places WHERE message_id = ?",
                Long.class, post.get("messageId").longValue())).isEqualTo(2);

        long aiPost = sharingPost(null, true, List.of(first));
        JsonNode ai = createShare(tripId, owner, postBody(aiPost));
        assertThat(ai.get("post").get("authorNickname").isNull()).isTrue();
        assertThat(ai.get("post").get("deleted").booleanValue()).isFalse();
        var history = chat.getMessages(tripId, owner.id(), null, 30);
        assertThat(history.items()).extracting(message -> message.type())
                .containsExactly("PLACE_SHARE", "POST_SHARE", "POST_SHARE");
        assertThat(history.items().get(1).places()).extracting(card -> card.placeId()).containsExactly(second, first);
        assertThat(trips.requireActiveMember(tripId, owner.id()).getPlanningVersion()).isZero();
    }

    @Test
    void rejectsSemanticAndMalformedTargetsWithoutSavingAnything() throws Exception {
        User owner = user();
        User author = user();
        long tripId = trip(owner);
        long placeId = sharingPlace();
        long deleted = sharingPost(owner, false, List.of(placeId));
        feedCommands.deletePost(owner.id(), deleted);
        long withdrawn = sharingPost(author, false, List.of(placeId));
        jdbc.update("UPDATE users SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", author.id());
        long noPlaces = sharingPost(owner, false, List.of());

        for (String body : List.of(
                "{}", "{\"type\":\"TEXT\",\"placeId\":1}",
                "{\"type\":\"PLACE_SHARE\"}", "{\"type\":\"PLACE_SHARE\",\"placeId\":0}",
                "{\"type\":\"POST_SHARE\",\"placeId\":1}",
                "{\"type\":\"PLACE_SHARE\",\"placeId\":1,\"postId\":1}",
                placeBody(Long.MAX_VALUE), postBody(Long.MAX_VALUE), postBody(deleted), postBody(withdrawn), postBody(noPlaces))) {
            share(tripId, owner, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("CHAT_SHARE_TARGET_INVALID"));
        }
        for (String body : List.of(
                "{\"type\":\"PLACE_SHARE\",\"placeId\":\"1\"}",
                "{\"type\":\"PLACE_SHARE\",\"placeId\":1.5}",
                "{\"type\":\"PLACE_SHARE\",\"placeId\":9223372036854775808}",
                "{\"type\":123,\"placeId\":1}")) {
            share(tripId, owner, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_messages WHERE trip_id = ?", Long.class, tripId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_message_places WHERE trip_id = ?", Long.class, tripId)).isZero();
    }

    @Test
    void preservesPlaceCardsAfterSourceDeletionAndAuthorWithdrawal() throws Exception {
        User owner = user();
        User author = user();
        long tripId = trip(owner);
        long first = sharingPlace();
        long second = sharingPlace();
        long deletedPost = sharingPost(owner, false, List.of(second, first));
        long withdrawnPost = sharingPost(author, false, List.of(first));
        createShare(tripId, owner, postBody(deletedPost));
        createShare(tripId, owner, postBody(withdrawnPost));
        feedCommands.deletePost(owner.id(), deletedPost);
        jdbc.update("UPDATE users SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", author.id());
        jdbc.update("DELETE FROM post_images WHERE post_id = ?", deletedPost);

        var items = chat.getMessages(tripId, owner.id(), null, 30).items();
        for (var message : items) {
            assertThat(message.post().deleted()).isTrue();
            assertThat(message.post().authorNickname()).isNull();
            assertThat(message.post().contentPreview()).isNull();
            assertThat(message.post().thumbnailUrl()).isNull();
            assertThat(message.places()).isNotEmpty();
        }
        assertThat(items.getFirst().post().postId()).isEqualTo(deletedPost);
        assertThat(items.getFirst().places()).extracting(card -> card.placeId()).containsExactly(second, first);
        assertThat(service.getSharedPlaces(tripId, owner.id(), 0, 20).totalElements()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_message_places WHERE trip_id = ?", Long.class, tripId))
                .isEqualTo(3);
    }

    @Test
    void cardsFollowCurrentPlanRegistrationAndNeverBorrowAnotherTripsState() throws Exception {
        User owner = user();
        long tripId = trip(owner);
        long otherTrip = trip(owner);
        long placeId = sharingPlace();
        plans.addPlace(otherTrip, owner.id(), new AddPlanPlaceRequest(placeId, 3L, 0L));
        createShare(tripId, owner, placeBody(placeId));
        assertStatus(tripId, owner, "UNREGISTERED", null);
        plans.addPlace(tripId, owner.id(), new AddPlanPlaceRequest(placeId, null, 0L));
        assertStatus(tripId, owner, "CANDIDATE", null);
        plans.movePlace(tripId, owner.id(), placeId, new MovePlanPlaceRequest(2L, 1L));
        assertStatus(tripId, owner, "DAY", 2);
        createShare(tripId, owner, placeBody(placeId));
        assertThat(trips.requireActiveMember(tripId, owner.id()).getPlanningVersion()).isEqualTo(2);
        plans.removePlace(tripId, owner.id(), placeId, new RemovePlanPlaceRequest(2L));
        assertStatus(tripId, owner, "CANDIDATE", null);
        plans.removePlace(tripId, owner.id(), placeId, new RemovePlanPlaceRequest(3L));
        assertStatus(tripId, owner, "UNREGISTERED", null);
        assertThat(service.getSharedPlaces(tripId, owner.id(), 0, 20).totalElements()).isEqualTo(1);
    }

    @Test
    void deduplicatesAndPaginatesByLatestReferenceTimestampThenPlaceId() throws Exception {
        User owner = user();
        long tripId = trip(owner);
        long first = sharingPlace();
        long second = sharingPlace();
        long third = sharingPlace();
        createShare(tripId, owner, placeBody(first));
        createShare(tripId, owner, postBody(sharingPost(owner, false, List.of(first, second, third))));
        jdbc.update("UPDATE chat_message_places SET created_at = '2026-12-22 11:00:00' WHERE trip_id = ?", tripId);
        jdbc.update("UPDATE chat_message_places SET created_at = '2026-12-22 11:00:01' WHERE trip_id = ? AND place_id = ?",
                tripId, first);
        mvc.perform(get("/api/v1/trips/{id}/shared-places", tripId).header(HttpHeaders.AUTHORIZATION, owner.auth())
                        .param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.hasNext").value(true))
                .andExpect(jsonPath("$.data.items[0].placeId").value(first))
                .andExpect(jsonPath("$.data.items[1].placeId").value(third))
                .andExpect(jsonPath("$.data.items[0].lastSharedAt").value("2026-12-22T11:00:01+09:00"));
        assertThat(service.getSharedPlaces(tripId, owner.id(), 1, 2).items())
                .extracting(item -> item.placeId()).containsExactly(second);
        assertThat(service.getSharedPlaces(tripId, owner.id(), Integer.MAX_VALUE, 50).items()).isEmpty();
        long emptyTrip = trip(owner);
        assertThat(service.getSharedPlaces(emptyTrip, owner.id(), 0, 20).items()).isEmpty();
    }

    @Test
    void participationBoundaryHidesOldMessagesButIncludesAllSharedPlacesAfterRejoin() throws Exception {
        User owner = user();
        User member = user();
        long tripId = trip(owner);
        long first = sharingPlace();
        long second = sharingPlace();
        var beforeJoin = createShare(tripId, owner, placeBody(first));
        join(tripId, owner, member);
        assertThat(chat.getMessages(tripId, member.id(), null, 30).items()).isEmpty();
        assertThat(service.getSharedPlaces(tripId, member.id(), 0, 20).totalElements()).isEqualTo(1);
        createShare(tripId, owner, placeBody(second));
        trips.leaveTrip(tripId, member.id());
        createShare(tripId, owner, placeBody(first));
        join(tripId, owner, member);
        assertThat(chat.getMessages(tripId, member.id(), null, 30).items()).isEmpty();
        assertThat(chat.getMessages(tripId, member.id(), beforeJoin.get("messageId").longValue(), 30).items()).isEmpty();
        assertThat(service.getSharedPlaces(tripId, member.id(), 0, 20).totalElements()).isEqualTo(2);
        createShare(tripId, owner, placeBody(second));
        assertThat(chat.getMessages(tripId, member.id(), null, 30).items()).hasSize(1);
    }

    @Test
    void enforcesAuthenticationMembershipDeletedTripsAndPaginationLimits() throws Exception {
        User owner = user();
        User outsider = user();
        long tripId = trip(owner);
        long placeId = sharingPlace();
        mvc.perform(post("/api/v1/trips/{id}/messages/share", tripId).contentType(MediaType.APPLICATION_JSON)
                        .content(placeBody(placeId))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/trips/{id}/shared-places", tripId)).andExpect(status().isUnauthorized());
        share(tripId, outsider, placeBody(Long.MAX_VALUE)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TRIP_FORBIDDEN"));
        mvc.perform(get("/api/v1/trips/{id}/shared-places", tripId).header(HttpHeaders.AUTHORIZATION, outsider.auth()))
                .andExpect(status().isForbidden());
        for (String size : List.of("0", "-1", "51")) {
            mvc.perform(get("/api/v1/trips/{id}/shared-places", tripId).header(HttpHeaders.AUTHORIZATION, owner.auth())
                            .param("size", size)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/trips/{id}/shared-places", tripId).header(HttpHeaders.AUTHORIZATION, owner.auth())
                        .param("page", "-1")).andExpect(status().isBadRequest());
        trips.leaveTrip(tripId, owner.id());
        share(tripId, owner, placeBody(placeId)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRIP_NOT_FOUND"));
        mvc.perform(get("/api/v1/trips/{id}/shared-places", tripId).header(HttpHeaders.AUTHORIZATION, owner.auth()))
                .andExpect(status().isNotFound());
    }

    @Test
    void transactionRollbackRemovesBothMessageAndReferences() {
        User owner = user();
        long tripId = trip(owner);
        long placeId = sharingPlace();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            service.share(tripId, owner.id(), new ShareMessageRequest("PLACE_SHARE", placeId, null));
            assertThat(service.getSharedPlaces(tripId, owner.id(), 0, 20).totalElements()).isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(chat.getMessages(tripId, owner.id(), null, 30).items()).isEmpty();
        assertThat(service.getSharedPlaces(tripId, owner.id(), 0, 20).items()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_message_places WHERE trip_id = ?", Long.class, tripId))
                .isZero();
    }

    private void assertStatus(long tripId, User owner, String status, Integer dayNumber) {
        var card = chat.getMessages(tripId, owner.id(), null, 30).items().getFirst().places().getFirst();
        var listed = service.getSharedPlaces(tripId, owner.id(), 0, 20).items().getFirst();
        assertThat(card.registration().status()).isEqualTo(status);
        assertThat(card.registration().dayNumber()).isEqualTo(dayNumber);
        assertThat(listed.registration()).isEqualTo(card.registration());
    }

    private JsonNode createShare(long tripId, User user, String body) throws Exception {
        String response = share(tripId, user, body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("data");
    }

    private ResultActions share(long tripId, User user, String body) throws Exception {
        return mvc.perform(post("/api/v1/trips/{id}/messages/share", tripId).header(HttpHeaders.AUTHORIZATION, user.auth())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String placeBody(long id) {
        return "{\"type\":\"PLACE_SHARE\",\"placeId\":" + id + "}";
    }

    private String postBody(long id) {
        return "{\"type\":\"POST_SHARE\",\"postId\":" + id + "}";
    }
}
