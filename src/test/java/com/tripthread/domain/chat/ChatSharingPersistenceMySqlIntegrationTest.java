package com.tripthread.domain.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.domain.chat.domain.StoredChatMessage;
import com.tripthread.domain.chat.mapper.ChatMapper;
import com.tripthread.domain.chat.mapper.ChatSharingMapper;
import com.tripthread.domain.plan.service.PlanRegistrationService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "CHAT_IT_DB_URL", matches = "jdbc:mysql://[^/]+/chat_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=chat-integration-secret-at-least-32-bytes-long",
        "spring.ai.openai.api-key=chat-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
@AutoConfigureMockMvc
class ChatSharingPersistenceMySqlIntegrationTest extends ChatMySqlTestSupport {
    @Autowired private ChatMapper messages;
    @Autowired private ChatSharingMapper sharing;
    @Autowired private PlanRegistrationService registrations;
    @Autowired private PlatformTransactionManager transactions;

    @Test
    void storesPostIdAndPreservedPlaceReferencesInInsertionOrder() {
        User owner = user();
        long tripId = trip(owner);
        long first = place();
        long second = place();
        jdbc.update("INSERT INTO posts(author_id, content) VALUES (?, 'shared fixture')", owner.id());
        Long postId = jdbc.queryForObject(
                "SELECT MAX(id) FROM posts WHERE author_id = ?", Long.class, owner.id());
        var message = StoredChatMessage.builder().tripId(tripId).senderUserId(owner.id())
                .type("POST_SHARE").postId(postId).build();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            messages.insertShare(message);
            sharing.insertReferences(tripId, message.getId(), List.of(second, first));
        });
        var row = messages.selectById(message.getId());
        assertThat(row.type()).isEqualTo("POST_SHARE");
        assertThat(row.postId()).isEqualTo(postId);
        assertThat(row.content()).isNull();
        assertThat(sharing.selectReferences(tripId, List.of(message.getId())))
                .extracting(reference -> reference.placeId()).containsExactly(second, first);
        jdbc.update("UPDATE posts SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", postId);
        jdbc.update("UPDATE users SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", owner.id());
        assertThat(sharing.countSharedPlaces(tripId)).isEqualTo(2);
    }

    @Test
    void groupsPerTripAndOrdersByLatestReferenceTimeThenPlaceId() {
        User owner = user();
        long tripId = trip(owner);
        long otherTrip = trip(owner);
        long first = place();
        long second = place();
        long third = place();
        share(tripId, owner, List.of(first, second));
        share(tripId, owner, List.of(first, third));
        share(otherTrip, owner, List.of(second));
        jdbc.update("UPDATE chat_message_places SET created_at = '2026-12-21 12:00:00' WHERE trip_id = ?", tripId);
        jdbc.update("UPDATE chat_message_places SET created_at = '2026-12-21 12:00:01' WHERE trip_id = ? AND place_id = ?",
                tripId, first);
        assertThat(sharing.countSharedPlaces(tripId)).isEqualTo(3);
        assertThat(sharing.countSharedPlaces(otherTrip)).isEqualTo(1);
        assertThat(sharing.selectSharedPlaces(tripId, 0, 2))
                .extracting(row -> row.placeId()).containsExactly(first, third);
        assertThat(sharing.selectSharedPlaces(tripId, 2, 2))
                .extracting(row -> row.placeId()).containsExactly(second);
        assertThat(sharing.selectSharedPlaces(tripId, 3, 2)).isEmpty();
    }

    @Test
    void failedReferenceInsertRollsBackTheNewMessageAndAllReferences() {
        User owner = user();
        long tripId = trip(owner);
        long placeId = place();
        var message = StoredChatMessage.builder().tripId(tripId).senderUserId(owner.id()).type("PLACE_SHARE").build();
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            messages.insertShare(message);
            sharing.insertReferences(tripId, message.getId(), List.of(placeId, placeId));
        })).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(messages.selectById(message.getId())).isNull();
        assertThat(sharing.countSharedPlaces(tripId)).isZero();
    }

    @Test
    void readsCurrentRegistrationWithinTheRequestedTripOnly() {
        User owner = user();
        long tripId = trip(owner);
        long otherTrip = trip(owner);
        long candidate = place();
        long dayPlace = place();
        long absent = place();
        jdbc.update("INSERT INTO trip_plan_places(trip_id, place_id, added_by_user_id) VALUES (?, ?, ?)",
                tripId, candidate, owner.id());
        jdbc.update("""
                INSERT INTO trip_plan_places(trip_id, place_id, day_number, visit_order, added_by_user_id)
                VALUES (?, ?, 2, 1, ?)
                """, tripId, dayPlace, owner.id());
        var result = registrations.getRegistrations(tripId, List.of(candidate, dayPlace, absent));
        assertThat(result).containsOnlyKeys(candidate, dayPlace);
        assertThat(result.get(candidate).dayNumber()).isNull();
        assertThat(result.get(dayPlace).dayNumber()).isEqualTo(2);
        assertThat(registrations.getRegistrations(otherTrip, List.of(candidate, dayPlace))).isEmpty();
        assertThat(registrations.getRegistrations(tripId, List.of())).isEmpty();
    }

    private long place() {
        String unique = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO places(external_id, name, region, category, address, latitude, longitude, thumbnail_url)
                VALUES (?, 'shared place', 'Jeju', 'CAFE', 'Jeju', 33.25, 126.50, 'https://example.test/place.jpg')
                """, unique);
        return jdbc.queryForObject("SELECT id FROM places WHERE external_id = ?", Long.class, unique);
    }

    private void share(long tripId, User owner, List<Long> placeIds) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.update("INSERT INTO posts(author_id, content, place_mode) VALUES (?, 'aggregation fixture', ?)",
                    owner.id(), placeIds.size() > 1 ? "MULTI" : "SINGLE");
            Long postId = jdbc.queryForObject(
                    "SELECT MAX(id) FROM posts WHERE author_id = ?", Long.class, owner.id());
            int order = 1;
            for (Long placeId : placeIds) {
                jdbc.update("INSERT INTO post_images(post_id, place_id, image_url, sort_order) VALUES (?, ?, ?, ?)",
                        postId, placeId, "https://example.test/shared.jpg", order++);
            }
            var message = StoredChatMessage.builder().tripId(tripId).senderUserId(owner.id())
                    .type("POST_SHARE").postId(postId).build();
            messages.insertShare(message);
            sharing.insertReferences(tripId, message.getId(), placeIds);
        });
    }
}
