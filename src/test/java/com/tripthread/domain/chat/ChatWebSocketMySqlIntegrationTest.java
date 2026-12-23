package com.tripthread.domain.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.chat.dto.request.ShareMessageRequest;
import com.tripthread.domain.chat.service.ChatSharingService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.messaging.support.AbstractMessageChannel;
import org.springframework.messaging.support.ExecutorChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "CHAT_IT_DB_URL", matches = "jdbc:mysql://[^/]+/chat_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.jwt.secret=chat-integration-secret-at-least-32-bytes-long",
        "spring.ai.openai.api-key=chat-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
@AutoConfigureMockMvc
class ChatWebSocketMySqlIntegrationTest extends ChatMySqlTestSupport {
    @LocalServerPort private int port;
    @Autowired private ObjectMapper json;
    @Autowired private SimpUserRegistry users;
    @Autowired private SimpleBrokerMessageHandler broker;
    @Autowired @Qualifier("clientInboundChannel") private AbstractMessageChannel inbound;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private JwtProperties jwtProperties;
    @Autowired private ChatSharingService sharing;

    @Test
    void restSharesPublishTheSamePlaceAndPostCardsToSenderAndMember() throws Exception {
        User owner = user();
        User member = user();
        long tripId = trip(owner);
        join(tripId, owner, member);
        long first = sharingPlace();
        long second = sharingPlace();
        long postId = sharingPost(owner, false, List.of(second, first, second));
        try (Client a = connect(owner, tripId); Client b = connect(member, tripId)) {
            a.subscribe(topic(tripId));
            b.subscribe(topic(tripId));
            for (String body : List.of(
                    "{\"type\":\"PLACE_SHARE\",\"placeId\":" + first + "}",
                    "{\"type\":\"POST_SHARE\",\"postId\":" + postId + "}")) {
                String response = mvc.perform(post("/api/v1/trips/{tripId}/messages/share", tripId)
                                .header("Authorization", owner.auth())
                                .contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
                JsonNode card = json.readTree(response).get("data");
                assertThat(a.message()).isEqualTo(card);
                assertThat(b.message()).isEqualTo(card);
                assertThat(card.get("content").isNull()).isTrue();
                assertThat(card.get("places").get(0).get("registration").get("status").stringValue())
                        .isEqualTo("UNREGISTERED");
            }
            var history = chat.getMessages(tripId, member.id(), null, 30).items();
            assertThat(history).hasSize(2);
            assertThat(history.getLast().places()).extracting(place -> place.placeId())
                    .containsExactly(second, first);
        }
    }

    @Test
    void sharesPublishOnlyAfterCommitAndRespectDepartureAndRejoin() throws Exception {
        User owner = user();
        User member = user();
        long tripId = trip(owner);
        join(tripId, owner, member);
        long placeId = sharingPlace();
        ShareMessageRequest request = new ShareMessageRequest("PLACE_SHARE", placeId, null);
        try (Client a = connect(owner, tripId); Client oldMember = connect(member, tripId)) {
            a.subscribe(topic(tripId));
            oldMember.subscribe(topic(tripId));
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                sharing.share(tripId, owner.id(), request);
                status.setRollbackOnly();
            });
            assertThat(a.frames.poll(400, TimeUnit.MILLISECONDS)).isNull();
            assertThat(oldMember.frames.poll(400, TimeUnit.MILLISECONDS)).isNull();
            assertThat(sharing.getSharedPlaces(tripId, owner.id(), 0, 20).items()).isEmpty();
            assertThat(chat.getMessages(tripId, owner.id(), null, 30).items()).isEmpty();
            trips.leaveTrip(tripId, member.id());
            assertThat(oldMember.closed.await(5, TimeUnit.SECONDS)).isTrue();
            sharing.share(tripId, owner.id(), request);
            a.message();
            join(tripId, owner, member);
            try (Client rejoined = connect(member, tripId)) {
                rejoined.subscribe(topic(tripId));
                assertThat(chat.getMessages(tripId, member.id(), null, 30).items()).isEmpty();
                assertThat(sharing.getSharedPlaces(tripId, member.id(), 0, 20).items()).hasSize(1);
                var committed = sharing.share(tripId, owner.id(), request);
                assertThat(a.message().get("messageId").longValue()).isEqualTo(committed.messageId());
                assertThat(rejoined.message().get("messageId").longValue()).isEqualTo(committed.messageId());
            }
        }
    }

    @Test
    void sendsTextToBothMembersAndSenderAndPersistsTheAuthenticatedSender() throws Exception {
        User owner = user();
        User member = user();
        long tripId = trip(owner);
        join(tripId, owner, member);
        try (Client a = connect(owner, tripId); Client b = connect(member, tripId)) {
            a.subscribe(topic(tripId));
            b.subscribe(topic(tripId));
            a.send(tripId, "{\"content\":\"안녕하세요\",\"senderUserId\":" + member.id() + "}");
            JsonNode first = a.message();
            JsonNode second = b.message();
            assertThat(first.get("messageId").longValue()).isEqualTo(second.get("messageId").longValue());
            assertThat(first.get("sender").get("userId").longValue()).isEqualTo(owner.id());
            assertThat(first.get("content").stringValue()).isEqualTo("안녕하세요");
            assertThat(first.get("createdAt").stringValue()).matches(".*\\.\\d{3}\\+09:00");
            assertThat(chat.getMessages(tripId, member.id(), null, 30).items().getFirst().messageId())
                    .isEqualTo(first.get("messageId").longValue());
        }
    }

    @Test
    void businessErrorsStayOnTheRequestingSessionAndConnectionRemainsUsable() throws Exception {
        User owner = user();
        long tripId = trip(owner);
        long otherTrip = trip(owner);
        try (Client a = connect(owner, tripId); Client otherDevice = connect(owner, tripId);
             Client otherRoom = connect(owner, otherTrip)) {
            a.subscribe("/user/queue/errors");
            otherDevice.subscribe("/user/queue/errors");
            otherRoom.subscribe("/user/queue/errors");
            a.subscribe(topic(tripId));
            otherDevice.subscribe(topic(tripId));
            for (var invalid : List.of(
                    Map.entry("{}", "CHAT_MESSAGE_EMPTY"),
                    Map.entry("{\"content\":\" \"}", "CHAT_MESSAGE_EMPTY"),
                    Map.entry("{\"content\":\"" + "가".repeat(1001) + "\"}", "CHAT_MESSAGE_TOO_LONG"),
                    Map.entry("{\"content\":123}", "COMMON_BAD_REQUEST"),
                    Map.entry("not json", "COMMON_BAD_REQUEST"))) {
                String body = invalid.getKey();
                a.send(tripId, body);
                Frame errorFrame = a.frames.poll(5, TimeUnit.SECONDS);
                assertThat(errorFrame).as("Error response for request body: %s", body).isNotNull();
                assertThat(errorFrame.command()).isEqualTo("MESSAGE");
                JsonNode error = json.readTree(errorFrame.body());
                assertThat(error.get("success").booleanValue()).isFalse();
                assertThat(error.get("code").stringValue()).isEqualTo(invalid.getValue());
                assertThat(otherDevice.frames.poll(200, TimeUnit.MILLISECONDS)).isNull();
                assertThat(otherRoom.frames.poll(200, TimeUnit.MILLISECONDS)).isNull();
            }
            a.send(tripId, "{\"content\":\"still connected\"}");
            assertThat(a.message().get("content").stringValue()).isEqualTo("still connected");
            assertThat(otherDevice.message().get("content").stringValue()).isEqualTo("still connected");
            assertThat(chat.getMessages(tripId, owner.id(), null, 30).items()).hasSize(1);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"nonMember", "invalidToken", "refreshToken", "missingToken", "deletedTrip"})
    void rejectsUnauthenticatedOrUnauthorizedConnectWithErrorAndClose(String reason) throws Exception {
        User owner = user();
        User outsider = user();
        long tripId = trip(owner);
        String token = owner.token();
        if (reason.equals("nonMember")) token = outsider.token();
        if (reason.equals("invalidToken")) token = "invalid-token";
        if (reason.equals("refreshToken")) token = tokens.createRefreshToken(owner.id());
        if (reason.equals("missingToken")) token = "";
        if (reason.equals("deletedTrip")) trips.leaveTrip(tripId, owner.id());
        try (Client client = new Client()) {
            client.connectFrame(token, tripId);
            Frame frame = client.next("ERROR");
            assertThat(json.readTree(frame.body()).get("success").booleanValue()).isFalse();
            assertThat(client.closed.await(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"crossSubscribe", "crossSend", "brokerSend", "privateQueue"})
    void rejectsCrossRoomOrUnapprovedDestinations(String reason) throws Exception {
        User owner = user();
        long tripId = trip(owner);
        long otherTrip = trip(owner);
        try (Client client = connect(owner, tripId)) {
            switch (reason) {
                case "crossSubscribe" -> client.raw("SUBSCRIBE\nid:bad\ndestination:" + topic(otherTrip) + "\n\n");
                case "crossSend" -> client.send(otherTrip, "{\"content\":\"blocked\"}");
                case "brokerSend" -> client.raw("SEND\ndestination:" + topic(tripId) + "\n\n{}");
                default -> client.raw("SUBSCRIBE\nid:bad\ndestination:/queue/errors\n\n");
            }
            assertThat(json.readTree(client.next("ERROR").body()).get("code").stringValue()).isEqualTo("TRIP_FORBIDDEN");
            assertThat(client.closed.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(chat.getMessages(tripId, owner.id(), null, 30).items()).isEmpty();
        }
    }

    @Test
    void departureClosesEveryOldSessionAndRejoinStartsWithANewBoundary() throws Exception {
        User owner = user();
        User member = user();
        long tripId = trip(owner);
        join(tripId, owner, member);
        try (Client ownerClient = connect(owner, tripId);
             Client firstTab = connect(member, tripId); Client secondTab = connect(member, tripId)) {
            ownerClient.subscribe(topic(tripId));
            firstTab.subscribe(topic(tripId));
            secondTab.subscribe(topic(tripId));
            trips.leaveTrip(tripId, member.id());
            assertThat(firstTab.closed.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(secondTab.closed.await(5, TimeUnit.SECONDS)).isTrue();
            ownerClient.send(tripId, "{\"content\":\"while away\"}");
            long awayId = ownerClient.message().get("messageId").longValue();
            join(tripId, owner, member);
            try (Client newTab = connect(member, tripId)) {
                newTab.subscribe(topic(tripId));
                assertThat(chat.getMessages(tripId, member.id(), null, 30).items()).isEmpty();
                ownerClient.send(tripId, "{\"content\":\"after rejoin\"}");
                assertThat(newTab.message().get("messageId").longValue()).isGreaterThan(awayId);
                ownerClient.message();
                trips.leaveTrip(tripId, member.id());
                assertThat(newTab.closed.await(5, TimeUnit.SECONDS)).isTrue();
            }
            trips.leaveTrip(tripId, owner.id());
            assertThat(ownerClient.closed.await(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void rollbackNeverPublishesAndACommittedMessageIsDelivered() throws Exception {
        User owner = user();
        long tripId = trip(owner);
        try (Client client = connect(owner, tripId)) {
            client.subscribe(topic(tripId));
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                text(tripId, owner, "rollback");
                status.setRollbackOnly();
            });
            assertThat(client.frames.poll(400, TimeUnit.MILLISECONDS)).isNull();
            assertThat(chat.getMessages(tripId, owner.id(), null, 30).items()).isEmpty();
            text(tripId, owner, "committed");
            assertThat(client.message().get("content").stringValue()).isEqualTo("committed");
        }
    }

    @Test
    void tokenExpiringAfterConnectIsRejectedOnTheNextSend() throws Exception {
        User owner = user();
        long tripId = trip(owner);
        var shortTokens = new JwtTokenProvider(new JwtProperties(jwtProperties.secret(), 1, 60, false, "Lax"));
        String shortToken = shortTokens.createAccessToken(owner.id(), "short@example.test", UserRole.USER);
        try (Client client = new Client()) {
            client.connectFrame(shortToken, tripId);
            client.next("CONNECTED");
            Thread.sleep(1200);
            client.send(tripId, "{\"content\":\"expired\"}");
            assertThat(json.readTree(client.next("ERROR").body()).get("code").stringValue()).isEqualTo("AUTH_TOKEN_EXPIRED");
            assertThat(client.closed.await(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void subscriptionWaitsForBrokerRegistrationEvenAfterUserRegistryHasPublishedIt() throws Exception {
        User owner = user();
        long tripId = trip(owner);
        String destination = topic(tripId);
        CountDownLatch reachedBroker = new CountDownLatch(1);
        CountDownLatch allowRegistration = new CountDownLatch(1);
        ExecutorChannelInterceptor blocker = new ExecutorChannelInterceptor() {
            @Override
            public Message<?> beforeHandle(Message<?> message, MessageChannel channel, MessageHandler handler) {
                if (handler == broker
                        && SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) == SimpMessageType.SUBSCRIBE
                        && destination.equals(SimpMessageHeaderAccessor.getDestination(message.getHeaders()))) {
                    reachedBroker.countDown();
                    try {
                        if (!allowRegistration.await(5, TimeUnit.SECONDS)) {
                            throw new AssertionError("Timed out waiting to release test subscription");
                        }
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(ex);
                    }
                }
                return message;
            }
        };
        inbound.addInterceptor(blocker);
        try (Client client = connect(owner, tripId); var executor = Executors.newSingleThreadExecutor()) {
            var subscribed = executor.submit(() -> {
                client.subscribe(destination);
                return null;
            });
            try {
                assertThat(reachedBroker.await(5, TimeUnit.SECONDS)).isTrue();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (users.findSubscriptions(sub -> destination.equals(sub.getDestination())).isEmpty()) {
                    assertThat(System.nanoTime()).isLessThan(deadline);
                    Thread.sleep(10);
                }
                assertThatThrownBy(() -> subscribed.get(200, TimeUnit.MILLISECONDS))
                        .isInstanceOf(TimeoutException.class);
            } finally {
                allowRegistration.countDown();
            }
            subscribed.get(5, TimeUnit.SECONDS);
            client.send(tripId, "{\"content\":\"after broker registration\"}");
            assertThat(client.message().get("content").stringValue()).isEqualTo("after broker registration");
        } finally {
            allowRegistration.countDown();
            inbound.removeInterceptor(blocker);
        }
    }

    private String topic(long tripId) {
        return "/topic/trips/" + tripId + "/messages";
    }

    private Client connect(User user, long tripId) throws Exception {
        Client client = new Client();
        client.connectFrame(user.token(), tripId);
        client.next("CONNECTED");
        return client;
    }

    private record Frame(String command, String body) {
    }

    private final class Client implements WebSocket.Listener, AutoCloseable {
        private final HttpClient http = HttpClient.newHttpClient();
        private final BlockingQueue<Frame> frames = new LinkedBlockingQueue<>();
        private final CountDownLatch closed = new CountDownLatch(1);
        private final StringBuilder pending = new StringBuilder();
        private WebSocket socket;

        Client() throws Exception {
            socket = http.newWebSocketBuilder()
                    .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/chat"), this).get(5, TimeUnit.SECONDS);
        }

        void connectFrame(String token, long tripId) {
            raw("CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer " + token
                    + "\ntripId:" + tripId + "\n\n");
        }

        void raw(String frame) {
            socket.sendText(frame + "\u0000", true).join();
        }

        void send(long tripId, String body) {
            raw("SEND\ndestination:/app/trips/" + tripId + "/messages\ncontent-type:application/json\n\n" + body);
        }

        void subscribe(String destination) throws Exception {
            String id = UUID.randomUUID().toString();
            raw("SUBSCRIBE\nid:" + id + "\ndestination:" + destination + "\n\n");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!isBrokerSubscriptionReady(id, destination)) {
                if (System.nanoTime() > deadline) {
                    throw new AssertionError("Broker subscription was not registered: " + destination + "; frames=" + frames);
                }
                Thread.sleep(10);
            }
        }

        private boolean isBrokerSubscriptionReady(String id, String destination) {
            for (var subscription : users.findSubscriptions(sub -> id.equals(sub.getId()))) {
                String sessionId = subscription.getSession().getId();
                String brokerDestination = "/user/queue/errors".equals(destination)
                        ? "/queue/errors-user" + sessionId : destination;
                var headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
                headers.setDestination(brokerDestination);
                var lookup = MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
                var registered = broker.getSubscriptionRegistry().findSubscriptions(lookup);
                if (registered.getOrDefault(sessionId, List.of()).contains(id)) {
                    return true;
                }
            }
            return false;
        }

        Frame next(String command) throws Exception {
            Frame frame = frames.poll(5, TimeUnit.SECONDS);
            assertThat(frame).as("Expected %s frame", command).isNotNull();
            assertThat(frame.command()).isEqualTo(command);
            return frame;
        }

        JsonNode message() throws Exception {
            Frame frame = next("MESSAGE");
            JsonNode body = json.readTree(frame.body());
            assertThat(body.isObject()).as("JSON object payload: %s", frame.body()).isTrue();
            return body;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            pending.append(data);
            int end;
            while ((end = pending.indexOf("\u0000")) >= 0) {
                String raw = pending.substring(0, end).stripLeading().replace("\r\n", "\n");
                pending.delete(0, end + 1);
                int bodyStart = raw.indexOf("\n\n");
                if (!raw.isBlank()) {
                    String command = raw.substring(0, raw.indexOf('\n'));
                    frames.add(new Frame(command, bodyStart < 0 ? "" : raw.substring(bodyStart + 2)));
                }
            }
            webSocket.request(1);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            closed.countDown();
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            closed.countDown();
        }

        @Override
        public void close() {
            if (socket != null) socket.abort();
            http.close();
        }
    }
}
