package com.tripthread.domain.user;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.chat.service.ChatService;
import com.tripthread.domain.feed.service.PostWithdrawalService;
import com.tripthread.domain.trip.service.TripChatService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.mapper.UserMapper;
import com.tripthread.domain.user.service.UserAccountService;
import com.tripthread.domain.user.service.UserService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.JwtTokenProvider;
import com.tripthread.global.storage.FileStorageService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

// Run against a disposable user_it_* schema initialized from db/schema.sql.
@Tag("integration")
@EnabledIfEnvironmentVariable(named = "USER_IT_DB_URL", matches = "jdbc:mysql://[^/]+/user_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=user-account-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=user-account-integration-test"
})
@AutoConfigureMockMvc
class UserAccountMySqlIntegrationTest {

    private static final String PASSWORD = "current password";

    @TempDir static Path uploads;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserAccountService accounts;
    @Autowired private UserService users;
    @Autowired private TransactionTemplate transactions;
    @Autowired private ChatService chat;
    @Autowired private TripChatService memberships;
    @Autowired private JwtTokenProvider tokens;
    @Autowired private MockMvc mvc;

    @MockitoSpyBean private TripService trips;
    @MockitoSpyBean private UserMapper mapper;
    @MockitoSpyBean private PasswordEncoder encoder;
    @MockitoSpyBean private FileStorageService storage;
    @MockitoSpyBean private PostWithdrawalService posts;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("USER_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("USER_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("USER_IT_DB_PASSWORD"));
        registry.add("app.storage.upload-dir", () -> uploads.toString());
    }

    @BeforeEach
    void requireDisposableSchema() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("user_it_[a-z0-9_]+");
    }

    @Test
    @Transactional
    void allowsCaseOnlyRenameButReservesOtherAccountsIncludingWithdrawnOnes() {
        long id = createUser();
        jdbc.update("UPDATE users SET nickname = 'Traveler' WHERE id = ?", id);
        assertThat(accounts.updateNickname(id, "traveler").nickname()).isEqualTo("traveler");
        assertThat(jdbc.queryForObject("SELECT nickname FROM users WHERE id = ?", String.class, id))
                .isEqualTo("traveler");
        long other = createUser();
        jdbc.update("UPDATE users SET deleted_at = NOW() WHERE id = ?", other);
        assertThatThrownBy(() -> accounts.updateNickname(id, nickname(other)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.USER_NICKNAME_ALREADY_EXISTS));
    }

    @Test
    void concurrentRenamesHaveOneWinnerAndOneConflict() throws Exception {
        long first = createUser();
        long second = createUser();
        String name = UUID.randomUUID().toString();
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> rename(start, first, name));
            var b = pool.submit(() -> rename(start, second, name));
            assertThat(Arrays.asList(a.get(10, SECONDS), b.get(10, SECONDS)))
                    .containsNull()
                    .anySatisfy(error -> assertThat(error).isInstanceOfSatisfying(BusinessException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.USER_NICKNAME_ALREADY_EXISTS)));
        }
        assertThat(count("SELECT COUNT(*) FROM users WHERE nickname = ?", name)).isOne();
    }

    @Test
    void storesFiveMiBAndPreservesFilesOnReplacementDeletionAndWithdrawal() throws Exception {
        long id = createUser();
        String bearer = "Bearer " + tokens.createAccessToken(id, email(id), UserRole.USER);
        mvc.perform(multipart(HttpMethod.PATCH, "/api/v1/users/me/profile-image")
                        .file(new MockMultipartFile("image", "photo.JPG", "image/jpeg", new byte[5 * 1024 * 1024]))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(id))
                .andExpect(jsonPath("$.data.profileImageUrl").isString());
        String first = profileImage(id);
        assertThat(first).startsWith("/uploads/profiles/").endsWith(".jpg");
        Path original = storedFile(first);
        assertThat(Files.size(original)).isEqualTo(5 * 1024 * 1024);

        Path replacement = storedFile(accounts.updateProfileImage(id, image()).profileImageUrl());
        accounts.deleteProfileImage(id);
        assertThat(profileImage(id)).isNull();
        assertThat(accounts.deleteProfileImage(id).profileImageUrl()).isNull();
        Path last = storedFile(accounts.updateProfileImage(id, image()).profileImageUrl());
        accounts.withdraw(id, PASSWORD);
        assertThat(original).exists();
        assertThat(replacement).exists();
        assertThat(last).exists();
    }

    @Test
    void databaseFailureRemovesOnlyNewUpload() throws Exception {
        long id = createUser();
        String previous = accounts.updateProfileImage(id, image()).profileImageUrl();
        var before = storedFiles();
        doThrow(new DataIntegrityViolationException("test update failure"))
                .when(mapper).updateProfileImage(eq(id), anyString());

        assertThatThrownBy(() -> accounts.updateProfileImage(id, image()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(storedFiles()).containsExactlyInAnyOrderElementsOf(before);
        assertThat(profileImage(id)).isEqualTo(previous);
        assertThat(storedFile(previous)).exists();
    }

    @Test
    void withdrawalDuringFileStorageRejectsNewImageAndKeepsPreviousFile() throws Exception {
        long id = createUser();
        String previous = accounts.updateProfileImage(id, image()).profileImageUrl();
        var before = storedFiles();
        var next = image();
        try (var worker = Executors.newSingleThreadExecutor()) {
            doAnswer(call -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                Object url = call.callRealMethod();
                worker.submit(() -> accounts.withdraw(id, PASSWORD)).get(10, SECONDS);
                return url;
            }).when(storage).storeImage(next, "profiles");

            assertThatThrownBy(() -> accounts.updateProfileImage(id, next))
                    .isInstanceOfSatisfying(BusinessException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_UNAUTHORIZED));
        }
        assertThat(storedFiles()).containsExactlyInAnyOrderElementsOf(before);
        assertThat(profileImage(id)).isEqualTo(previous);
        assertThat(storedFile(previous)).exists();
    }

    @Test
    void outerRollbackRestoresUrlAndRemovesOnlyTheNewFile() throws Exception {
        long id = createUser();
        String previous = accounts.updateProfileImage(id, image()).profileImageUrl();
        var before = storedFiles();
        var next = image();
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return call.callRealMethod();
        }).when(storage).storeImage(next, "profiles");

        String url = transactions.execute(status -> {
            String updated = accounts.updateProfileImage(id, next).profileImageUrl();
            assertThat(profileImage(id)).isEqualTo(updated);
            assertThat(storedFile(updated)).exists();
            status.setRollbackOnly();
            return updated;
        });

        verify(storage).deleteQuietly(url);
        assertThat(profileImage(id)).isEqualTo(previous);
        assertThat(storedFiles()).containsExactlyInAnyOrderElementsOf(before);
    }

    @Test
    void withdrawsFromAllTripsAndKeepsSharedCardsAndIdentifiers() {
        long id = createUser();
        long other = createUser();
        insertPostsAndTokens(id);
        jdbc.update("""
                INSERT INTO refresh_tokens (user_id, token_hash, expires_at)
                VALUES (?, ?, NOW() + INTERVAL 1 DAY), (?, ?, NOW() - INTERVAL 1 DAY)
                """, other, "other" + other, id, "expired" + id);
        jdbc.update("""
                INSERT INTO posts (id, author_id, content, deleted_at) VALUES
                (?, ?, 'shared', NULL), (?, ?, 'deleted', '2020-01-01'), (?, ?, 'other', NULL)
                """, id, id, id + 1, id, other, other);
        jdbc.update("""
                INSERT INTO places
                    (id, external_id, name, region, category, address, latitude, longitude, thumbnail_url)
                VALUES (?, ?, '바다', '제주', 'ATTRACTION', '제주', 33, 126, '/sea')
                """, id, "share" + id);
        jdbc.update("INSERT INTO post_images (post_id, place_id, image_url, sort_order) VALUES (?, ?, '/sea', 1)",
                id, id);
        long solo = createTrip(id);
        long shared = createTrip(other);
        jdbc.update("INSERT INTO trip_members (trip_id, user_id) VALUES (?, ?)", shared, id);
        jdbc.update("""
                INSERT INTO chat_messages (id, trip_id, sender_user_id, message_type, post_id)
                VALUES (?, ?, ?, 'POST_SHARE', ?)
                """, id, shared, id, id);
        jdbc.update("INSERT INTO chat_message_places (trip_id, message_id, place_id) VALUES (?, ?, ?)", shared, id, id);

        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        accounts.withdraw(id, PASSWORD);

        assertThat(count("SELECT COUNT(*) FROM users WHERE id = ? AND deleted_at IS NOT NULL", id)).isOne();
        assertThat(users.existsByEmailIncludingWithdrawn(email(id))).isTrue();
        assertThat(users.existsByNicknameIncludingWithdrawn(nickname(id))).isTrue();
        assertThat(count("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NOT NULL", id))
                .isEqualTo(2);
        assertThat(count("""
                SELECT COUNT(*) FROM refresh_tokens WHERE token_hash IN (?, ?) AND revoked_at IS NULL
                """, "expired" + id, "other" + other)).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM posts WHERE author_id = ? AND deleted_at IS NULL", id)).isZero();
        assertThat(count("SELECT COUNT(*) FROM posts WHERE id = ? AND deleted_at = '2020-01-01'", id + 1)).isOne();
        assertThat(count("SELECT COUNT(*) FROM posts WHERE id = ? AND deleted_at IS NULL", other)).isOne();
        assertThat(count("SELECT COUNT(*) FROM post_images WHERE post_id = ?", id)).isOne();
        assertThat(count("SELECT COUNT(*) FROM chat_message_places WHERE message_id = ? AND place_id = ?", id, id))
                .isOne();
        assertThat(count("SELECT COUNT(*) FROM trip_members WHERE user_id = ? AND left_at IS NOT NULL", id))
                .isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM trips WHERE id = ? AND deleted_at IS NOT NULL", solo)).isOne();
        assertThat(count("SELECT COUNT(*) FROM trips WHERE id = ? AND deleted_at IS NULL", shared)).isOne();
        assertThat(trips.isActiveMember(shared, other)).isTrue();
    }

    @Test
    void failureAfterDeletingPostsRollsBackDepartureAccountTokensAndPosts() {
        long id = createUser();
        long trip = createTrip(id);
        insertPostsAndTokens(id);
        // MANDATORY 프록시는 실제 탈퇴 호출에서만 통과하고, 예외 설정은 내부 spy에 적용한다.
        PostWithdrawalService target = AopTestUtils.getUltimateTargetObject(posts);
        doAnswer(call -> {
            call.callRealMethod();
            assertDeparted(id, trip);
            assertThat(count("SELECT COUNT(*) FROM users WHERE id = ? AND deleted_at IS NOT NULL", id)).isOne();
            assertThat(count("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NOT NULL", id))
                    .isEqualTo(2);
            assertThat(count("SELECT COUNT(*) FROM posts WHERE author_id = ? AND deleted_at IS NOT NULL", id)).isOne();
            throw new IllegalStateException("test post failure");
        }).when(target).deletePostsOnWithdraw(id);

        assertThatThrownBy(() -> accounts.withdraw(id, PASSWORD)).isInstanceOf(IllegalStateException.class)
                .hasMessage("test post failure");

        assertWithdrawalRolledBack(id, trip);
    }

    @Test
    void passwordChangeAfterUnlockedBcryptRollsBackDeparture() {
        long id = createUser();
        long trip = createTrip(id);
        insertPostsAndTokens(id);
        String original = mapper.findAuthAccountById(id).orElseThrow().passwordHash();
        String changed = encoder.encode("new password");
        try (var worker = Executors.newSingleThreadExecutor()) {
            doAnswer(call -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                Object matched = call.callRealMethod();
                worker.submit(() -> transactions.executeWithoutResult(status -> {
                    assertThat(jdbc.queryForObject("SELECT id FROM users WHERE id = ? FOR UPDATE NOWAIT",
                            Long.class, id)).isEqualTo(id);
                    users.changePassword(id, changed);
                })).get(10, SECONDS);
                return matched;
            }).when(encoder).matches(PASSWORD, original);
            doAnswer(call -> {
                call.callRealMethod();
                assertDeparted(id, trip);
                return null;
            }).when(trips).leaveAllTripsOnWithdraw(id);

            assertThatThrownBy(() -> accounts.withdraw(id, PASSWORD))
                    .isInstanceOfSatisfying(BusinessException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.USER_INVALID_CURRENT_PASSWORD));
        }
        verify(trips).leaveAllTripsOnWithdraw(id);
        assertWithdrawalRolledBack(id, trip);
        assertThat(mapper.findAuthAccountById(id).orElseThrow().passwordHash()).isEqualTo(changed);
    }

    @Test
    void chatHoldingTripLockCanInsertBeforeConcurrentWithdrawal() throws Exception {
        long id = createUser();
        long trip = createTrip(id);
        var membership = memberships.getMembership(trip, id);
        var locked = new CompletableFuture<Void>();
        var departing = new CompletableFuture<Void>();
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel())
                    .isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
            departing.complete(null);
            return call.callRealMethod();
        }).when(trips).leaveAllTripsOnWithdraw(id);

        try (var worker = Executors.newSingleThreadExecutor()) {
            var writer = worker.submit(() -> transactions.executeWithoutResult(status -> {
                trips.requireActiveMemberForUpdate(trip, id);
                locked.complete(null);
                departing.orTimeout(10, SECONDS).join();
                // 탈퇴가 users를 먼저 잠갔다면 이 시점에 채팅 INSERT의 FK 검사와 교착된다.
                chat.sendText(trip, id, membership, "before withdrawal");
            }));
            locked.get(10, SECONDS);
            accounts.withdraw(id, PASSWORD);
            writer.get(10, SECONDS);
        }
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE trip_id = ? AND sender_user_id = ?", trip, id))
                .isOne();
        assertDeparted(id, trip);
        assertThat(count("SELECT COUNT(*) FROM users WHERE id = ? AND deleted_at IS NOT NULL", id)).isOne();
    }

    private long createTrip(long owner) {
        long trip = ThreadLocalRandom.current().nextLong(100_000L, 1_000_000_000_000L);
        jdbc.update("""
                INSERT INTO trips (id, title, start_date, end_date, created_by_user_id)
                VALUES (?, 'test', CURDATE(), CURDATE(), ?)
                """, trip, owner);
        jdbc.update("INSERT INTO trip_members (trip_id, user_id) VALUES (?, ?)", trip, owner);
        return trip;
    }

    private void assertDeparted(long id, long trip) {
        assertThat(count("SELECT COUNT(*) FROM trips WHERE id = ? AND deleted_at IS NOT NULL", trip)).isOne();
        assertThat(count("""
                SELECT COUNT(*) FROM trip_members WHERE trip_id = ? AND user_id = ? AND left_at IS NOT NULL
                """, trip, id)).isOne();
    }

    private void assertWithdrawalRolledBack(long id, long trip) {
        assertThat(count("SELECT COUNT(*) FROM trips WHERE id = ? AND deleted_at IS NULL", trip)).isOne();
        assertThat(count("SELECT COUNT(*) FROM trip_members WHERE trip_id = ? AND user_id = ? AND left_at IS NULL",
                trip, id)).isOne();
        assertThat(count("SELECT COUNT(*) FROM users WHERE id = ? AND deleted_at IS NULL", id)).isOne();
        assertThat(count("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL", id))
                .isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM posts WHERE author_id = ? AND deleted_at IS NULL", id)).isOne();
    }

    private Throwable rename(CyclicBarrier start, long id, String name) throws Exception {
        start.await(5, SECONDS);
        return catchThrowable(() -> accounts.updateNickname(id, name));
    }

    private long createUser() {
        long id = ThreadLocalRandom.current().nextLong(100_000L, 1_000_000_000_000L);
        jdbc.update("INSERT INTO users (id, email, password_hash, nickname) VALUES (?, ?, ?, ?)",
                id, email(id), encoder.encode(PASSWORD), nickname(id));
        return id;
    }

    private String email(long id) {
        return id + "@example.test";
    }

    private String nickname(long id) {
        return "member" + id;
    }

    private void insertPostsAndTokens(long id) {
        jdbc.update("INSERT INTO posts (author_id, content) VALUES (?, 'active')", id);
        for (int i = 0; i < 2; i++) {
            jdbc.update("""
                    INSERT INTO refresh_tokens (user_id, token_hash, expires_at)
                    VALUES (?, ?, NOW() + INTERVAL 1 DAY)
                    """, id, UUID.randomUUID().toString());
        }
    }

    private int count(String query, Object... args) {
        return jdbc.queryForObject(query, Integer.class, args);
    }

    private MockMultipartFile image() {
        return new MockMultipartFile("image", "avatar.webp", "image/webp", new byte[]{1, 2, 3});
    }

    private String profileImage(long id) {
        return jdbc.queryForObject("SELECT profile_image_url FROM users WHERE id = ?", String.class, id);
    }

    private Path storedFile(String url) {
        return uploads.resolve(url.substring("/uploads/".length()));
    }

    private List<Path> storedFiles() throws IOException {
        try (var files = Files.walk(uploads)) {
            return files.filter(Files::isRegularFile).toList();
        }
    }
}
