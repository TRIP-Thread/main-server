package com.tripthread.domain.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.trip.service.TripChatServiceImpl;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
class ChatMySqlIntegrationTest extends ChatMySqlTestSupport {
    @Autowired private PlatformTransactionManager transactions;
    @MockitoSpyBean private TripChatServiceImpl membershipSpy;

    @Test
    void paginatesWithinCurrentParticipationAndReturnsFullTextWithMillisecondTimestamp() throws Exception {
        User owner = user();
        User member = user();
        long tripId = trip(owner);
        var beforeJoin = text(tripId, owner, "before join");
        join(tripId, owner, member);
        var first = text(tripId, owner, "first");
        var second = text(tripId, member, "가".repeat(1000));
        var third = text(tripId, owner, "third");

        mvc.perform(get("/api/v1/trips/{id}/messages", tripId).param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, member.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].messageId").value(second.messageId()))
                .andExpect(jsonPath("$.data.items[0].content").value("가".repeat(1000)))
                .andExpect(jsonPath("$.data.items[0].post").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0].places").isEmpty())
                .andExpect(jsonPath("$.data.items[0].createdAt").value(
                        org.hamcrest.Matchers.matchesPattern(".*\\.\\d{3}\\+09:00")))
                .andExpect(jsonPath("$.data.items[1].messageId").value(third.messageId()))
                .andExpect(jsonPath("$.data.nextCursor").value(second.messageId()))
                .andExpect(jsonPath("$.data.hasNext").value(true));
        var last = chat.getMessages(tripId, member.id(), second.messageId(), 2);
        assertThat(last.items()).extracting(message -> message.messageId()).containsExactly(first.messageId());
        assertThat(last.hasNext()).isFalse();
        assertThat(last.nextCursor()).isNull();
        assertThat(chat.getMessages(tripId, member.id(), beforeJoin.messageId(), 30).items()).isEmpty();

        trips.leaveTrip(tripId, member.id());
        var away = text(tripId, owner, "away");
        join(tripId, owner, member);
        assertThat(chat.getMessages(tripId, member.id(), second.messageId(), 30).items()).isEmpty();
        assertThat(chat.getMessages(tripId, member.id(), null, 30).items()).isEmpty();
        var afterRejoin = text(tripId, owner, "after rejoin");
        assertThat(afterRejoin.messageId()).isGreaterThan(away.messageId());
        assertThat(chat.getMessages(tripId, member.id(), null, 30).items())
                .extracting(message -> message.messageId()).containsExactly(afterRejoin.messageId());
    }

    @Test
    void readPositionAdvancesMonotonicallyAndTripListCountsOnlyOtherSenders() throws Exception {
        User owner = user();
        User member = user();
        long tripId = trip(owner);
        text(tripId, owner, "before");
        join(tripId, owner, member);
        assertThat(chat.markRead(tripId, member.id()).lastReadMessageId()).isNull();
        text(tripId, owner, "unread");
        var own = text(tripId, member, "my own");
        mvc.perform(get("/api/v1/trips").header(HttpHeaders.AUTHORIZATION, member.auth()))
                .andExpect(jsonPath("$.data.items[0].unreadCount").value(1));
        mvc.perform(post("/api/v1/trips/{id}/messages/read", tripId)
                        .header(HttpHeaders.AUTHORIZATION, member.auth()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.lastReadMessageId").value(own.messageId()));
        mvc.perform(get("/api/v1/trips").header(HttpHeaders.AUTHORIZATION, member.auth()))
                .andExpect(jsonPath("$.data.items[0].unreadCount").value(0));
        var latest = text(tripId, owner, "latest");
        var ready = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { ready.await(5, TimeUnit.SECONDS); return chat.markRead(tripId, member.id()); });
            var second = executor.submit(() -> { ready.await(5, TimeUnit.SECONDS); return chat.markRead(tripId, member.id()); });
            assertThat(first.get(10, TimeUnit.SECONDS).lastReadMessageId()).isEqualTo(latest.messageId());
            assertThat(second.get(10, TimeUnit.SECONDS).lastReadMessageId()).isEqualTo(latest.messageId());
        }
        assertThat(chat.markRead(tripId, member.id()).lastReadMessageId()).isEqualTo(latest.messageId());
    }

    @Test
    void requestStartedBeforeRejoinCannotMarkTheNewParticipationRead() throws Exception {
        User owner = user();
        User member = user();
        long tripId = trip(owner);
        join(tripId, owner, member);
        text(tripId, owner, "old participation");
        CountDownLatch captured = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean first = new AtomicBoolean(true);
        doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            if (Thread.currentThread().getName().startsWith("old-read") && first.compareAndSet(true, false)) {
                captured.countDown();
                assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            }
            return result;
        }).when(membershipSpy).getMembership(eq(tripId), eq(member.id()));

        try (var executor = Executors.newSingleThreadExecutor(task -> new Thread(task, "old-read"))) {
            var oldRead = executor.submit(() -> chat.markRead(tripId, member.id()));
            try {
                assertThat(captured.await(5, TimeUnit.SECONDS)).isTrue();
                trips.leaveTrip(tripId, member.id());
                text(tripId, owner, "away");
                join(tripId, owner, member);
                text(tripId, owner, "new unread");
            } finally {
                release.countDown();
            }
            assertThat(oldRead.get(10, TimeUnit.SECONDS).lastReadMessageId()).isNull();
        }
        assertThat(memberships.getMembership(tripId, member.id()).lastReadMessageId()).isNull();
    }

    @Test
    void guardsRestEndpointsAndRejectsInvalidQueries() throws Exception {
        User owner = user();
        User outsider = user();
        long tripId = trip(owner);
        mvc.perform(get("/api/v1/trips/{id}/messages", tripId).header(HttpHeaders.AUTHORIZATION, outsider.auth()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TRIP_FORBIDDEN"));
        mvc.perform(post("/api/v1/trips/{id}/messages/read", tripId).header(HttpHeaders.AUTHORIZATION, outsider.auth()))
                .andExpect(status().isForbidden());
        for (String size : List.of("0", "51", "-1")) {
            mvc.perform(get("/api/v1/trips/{id}/messages", tripId).param("size", size)
                            .header(HttpHeaders.AUTHORIZATION, owner.auth()))
                    .andExpect(status().isBadRequest());
        }
        trips.leaveTrip(tripId, owner.id());
        mvc.perform(get("/api/v1/trips/{id}/messages", tripId).header(HttpHeaders.AUTHORIZATION, owner.auth()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/trips/{id}/messages/read", tripId).header(HttpHeaders.AUTHORIZATION, owner.auth()))
                .andExpect(status().isNotFound());
    }

    @Test
    void rollbackRemovesInsertedTextAndReadCursorTogether() {
        User owner = user();
        long tripId = trip(owner);
        var tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> {
            var message = text(tripId, owner, "rolled back");
            assertThat(chat.markRead(tripId, owner.id()).lastReadMessageId()).isEqualTo(message.messageId());
            status.setRollbackOnly();
        });
        assertThat(chat.getMessages(tripId, owner.id(), null, 30).items()).isEmpty();
        assertThat(memberships.getMembership(tripId, owner.id()).lastReadMessageId()).isNull();
    }

    @Test
    void keepsMessageSenderLabelSafeAfterWithdrawalAndCountsUnicodeCharacters() {
        User owner = user();
        User member = user();
        long tripId = trip(owner);
        join(tripId, owner, member);
        var message = text(tripId, member, "😀".repeat(1000));
        assertThat(message.content().codePointCount(0, message.content().length())).isEqualTo(1000);
        jdbc.update("UPDATE users SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", member.id());
        var history = chat.getMessages(tripId, owner.id(), null, 30);
        assertThat(history.items().getFirst().sender().nickname()).isEqualTo("탈퇴한 사용자");
        assertThat(history.items().getFirst().sender().profileImageUrl()).isNull();
        assertThatThrownBy(() -> text(tripId, member, "withdrawn")).isInstanceOf(
                com.tripthread.global.error.BusinessException.class);
    }
}
