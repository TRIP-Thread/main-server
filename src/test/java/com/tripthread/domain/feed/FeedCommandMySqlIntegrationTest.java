package com.tripthread.domain.feed;

import static com.tripthread.domain.feed.enums.PostPlaceMode.MULTI;
import static com.tripthread.domain.feed.enums.PostPlaceMode.SINGLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.domain.feed.dto.PostShareData;
import com.tripthread.domain.feed.dto.request.CreatePostRequest;
import com.tripthread.domain.feed.dto.response.PostDetailResponse;
import com.tripthread.domain.feed.dto.response.PostDetailResponse.DetailImage;
import com.tripthread.domain.feed.dto.response.PostLikeResponse;
import com.tripthread.domain.feed.mapper.FeedCommandMapper;
import com.tripthread.domain.feed.service.FeedCommandService;
import com.tripthread.domain.feed.service.FeedService;
import com.tripthread.domain.feed.service.PostWithdrawalService;
import com.tripthread.domain.user.service.UserAccountService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "FEED_IT_DB_URL", matches = "jdbc:mysql://[^/]+/feed_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=feed-command-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=feed-command-integration-test"
})
class FeedCommandMySqlIntegrationTest {

    private static final CreatePostRequest REQUEST = new CreatePostRequest("제주", SINGLE, List.of(712L));
    private static final MultipartFile IMAGE = new MockMultipartFile("images", "a.jpg", "image/jpeg", new byte[]{1});
    @TempDir static Path uploads;

    @Autowired private FeedCommandService commands;
    @Autowired private FeedService feed;
    @Autowired private UserAccountService accounts;
    @Autowired private PostWithdrawalService withdrawal;
    @Autowired private PasswordEncoder passwords;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private FeedCommandMapper mapper;
    private boolean fixturesCreated;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        FeedMySqlIntegrationTest.mysqlProperties(registry);
        registry.add("app.storage.upload-dir", () -> uploads.toString());
    }

    @BeforeEach
    void insertFixtures() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("feed_it_[a-z0-9_]+");
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.update("""
                    INSERT INTO users (id, email, nickname, password_hash) VALUES
                    (701, 'feed701@example.com', '피드701', ?), (702, 'feed702@example.com', '피드702', 'unused')
                    """, passwords.encode("test-password"));
            jdbc.update("""
                    INSERT INTO places
                    (id, external_id, name, region, category, address, latitude, longitude, thumbnail_url)
                    VALUES (712, 'feed712', '카페', '제주', 'CAFE', '해안로', 33.2, 126.5, 'cafe.jpg'),
                           (713, 'feed713', '식당', '제주', 'RESTAURANT', '중앙로', 33.1, 126.6, 'food.jpg')
                    """);
        });
        fixturesCreated = true;
    }

    @AfterEach
    void removeCommittedFixtures() {
        if (!fixturesCreated) {
            return;
        }
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.update("""
                    DELETE FROM chat_message_places
                    WHERE trip_id IN (SELECT id FROM trips WHERE created_by_user_id = 701)
                    """);
            jdbc.update("DELETE FROM chat_messages WHERE sender_user_id = 701");
            jdbc.update("DELETE FROM trips WHERE created_by_user_id = 701");
            jdbc.update("DELETE FROM post_likes WHERE user_id IN (701, 702)");
            jdbc.update("DELETE FROM post_images WHERE post_id IN (SELECT id FROM posts WHERE author_id = 701)");
            jdbc.update("DELETE FROM posts WHERE author_id = 701");
            jdbc.update("DELETE FROM places WHERE id IN (712, 713)");
            jdbc.update("DELETE FROM users WHERE id IN (701, 702)");
        });
    }

    @Test
    void createPatchAndDeletePreserveImageOrderFilesAndChatReferences() throws Exception {
        String content = "🌊".repeat(1000);
        var ids = List.of(713L, 712L, 713L, 713L, 712L);
        var request = new CreatePostRequest(content, MULTI, ids);
        var images = IntStream.rangeClosed(1, 5)
                .<MultipartFile>mapToObj(i -> new MockMultipartFile(
                        "images", i + ".jpg", "image/jpeg", new byte[]{(byte) i}))
                .toList();
        var post = commands.createPost(701, request, images);
        long id = post.postId();
        assertThat(post.content()).isEqualTo(content);
        assertThat(post.mine()).isTrue();
        assertThat(post.aiGenerated()).isFalse();
        assertThat(post.author().userId()).isEqualTo(701);
        assertThat(post.placeMode()).isEqualTo(MULTI);
        assertThat(post.images()).extracting(DetailImage::sortOrder).containsExactly(1, 2, 3, 4, 5);
        assertThat(post.images()).extracting(image -> image.place().placeId()).isEqualTo(ids);
        assertThat(post.images()).extracting(DetailImage::imageUrl).doesNotHaveDuplicates();
        assertThat(feed.getPostShareData(id).placeIds()).containsExactly(713L, 712L);
        jdbc.update("""
                INSERT INTO trips (id, title, start_date, end_date, created_by_user_id)
                VALUES (701, '피드 여행', CURRENT_DATE, CURRENT_DATE, 701)
                """);
        jdbc.update("""
                INSERT INTO chat_messages (id, trip_id, sender_user_id, message_type, post_id)
                VALUES (701, 701, 701, 'POST_SHARE', ?)
                """, id);
        jdbc.update("""
                INSERT INTO chat_message_places (trip_id, message_id, place_id)
                VALUES (701, 701, 713), (701, 701, 712)
                """);

        var updated = commands.updatePost(701, id, "바뀐 본문");
        assertThat(updated.images()).isEqualTo(post.images());
        assertThat(updated.author()).isEqualTo(post.author());
        assertThat(updated.placeMode()).isEqualTo(MULTI);
        assertThat(updated.content()).isEqualTo("바뀐 본문");
        assertThat(feed.getPostShareData(id).contentPreview()).isEqualTo("바뀐 본문");

        commands.deletePost(701, id);
        assertThatThrownBy(() -> feed.getPost(701, id)).satisfies(ex -> assertError(ex, ErrorCode.FEED_POST_NOT_FOUND));
        assertThat(feed.findPosts(701, 0, 20).items()).noneMatch(item -> item.postId() == id);
        assertThat(feed.getPostShareData(id)).isEqualTo(new PostShareData(id, true, null, null, null, List.of()));
        assertThat(jdbc.queryForObject("SELECT post_id FROM chat_messages WHERE id = 701", Long.class)).isEqualTo(id);
        assertThat(jdbc.queryForList("SELECT place_id FROM chat_message_places WHERE message_id = 701", Long.class))
                .containsExactlyInAnyOrder(712L, 713L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM post_images WHERE post_id = ?", Long.class, id))
                .isEqualTo(5);
        for (var image : post.images()) {
            assertThat(image.imageUrl()).startsWith("/uploads/posts/");
            assertThat(Files.readAllBytes(path(image))).containsExactly((byte) image.sortOrder());
        }
    }

    @Test
    void outerRollbackDiscardsUploadedFilesAndSinglePlaceIsExpanded() {
        var post = new TransactionTemplate(transactions).execute(status -> {
            var created = commands.createPost(701, REQUEST, List.of(IMAGE, IMAGE));
            assertThat(created.images()).extracting(i -> i.place().placeId()).containsExactly(712L, 712L);
            created.images().forEach(image -> assertThat(path(image)).exists());
            status.setRollbackOnly();
            return created;
        });
        post.images().forEach(image -> assertThat(path(image)).doesNotExist());
        assertThat(feed.getPostShareData(post.postId())).isNull();
    }

    @Test
    void fileErrorsRemoveOnlyThisRequestsFiles() throws Exception {
        var previous = createPost();
        var before = files();
        assertInvalidFile("empty.jpg", "image/jpeg", 0, ErrorCode.FILE_EMPTY);
        assertInvalidFile("invalid.exe", "image/jpeg", 1, ErrorCode.FILE_INVALID_TYPE);
        assertInvalidFile("invalid.png", "text/plain", 1, ErrorCode.FILE_INVALID_TYPE);
        assertInvalidFile("large.jpg", "image/jpeg", 5 * 1024 * 1024 + 1, ErrorCode.FILE_SIZE_EXCEEDED);
        assertThat(files()).containsExactlyInAnyOrderElementsOf(before);
        assertThat(path(previous.images().getFirst())).exists();
        assertThat(postCount()).isOne();
    }

    @Test
    void imageForeignKeyFailureRollsBackPostAndCleansBothUploads() throws Exception {
        var before = files();
        var removePlaceAfterValidation = new MockMultipartFile("images", "b.jpg", "image/jpeg", new byte[]{2}) {
            @Override
            public InputStream getInputStream() throws IOException {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                assertThat(jdbc.update("DELETE FROM places WHERE id = 712")).isOne();
                return super.getInputStream();
            }
        };
        assertThatThrownBy(() -> commands.createPost(701, REQUEST, List.of(IMAGE, removePlaceAfterValidation)))
                .hasCauseInstanceOf(DataIntegrityViolationException.class)
                .satisfies(ex -> assertError(ex, ErrorCode.COMMON_INTERNAL_ERROR));
        assertThat(postCount()).isZero();
        assertThat(files()).containsExactlyInAnyOrderElementsOf(before);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void unknownCompletionChecksActualDatabaseOutcomeBeforeDeletingFiles(boolean committed) {
        // 실제 MySQL에서 커밋 또는 롤백한 직후 응답 유실을 모의해 Spring에 STATUS_UNKNOWN을 전달한다.
        var manager = new DataSourceTransactionManager(dataSource) {
            @Override
            protected void doCommit(DefaultTransactionStatus status) {
                if (committed) {
                    super.doCommit(status);
                } else {
                    super.doRollback(status);
                }
                throw new TransactionSystemException("commit reply lost");
            }
        };
        var created = new AtomicReference<PostDetailResponse>();
        assertThatThrownBy(() -> new TransactionTemplate(manager).executeWithoutResult(status ->
                created.set(commands.createPost(701, REQUEST, List.of(IMAGE, IMAGE)))))
                .isInstanceOf(TransactionSystemException.class).hasMessage("commit reply lost");

        var post = created.get();
        assertThat(postCount()).isEqualTo(committed ? 1 : 0);
        for (var image : post.images()) {
            assertThat(Files.exists(path(image))).isEqualTo(committed);
        }
        if (committed) {
            commands.deletePost(701, post.postId());
            assertThat(mapper.selectStoredPostId(post.postId())).isEqualTo(post.postId());
        }
    }

    @Test
    void independentCheckDoesNotMistakePendingInsertForRollback() {
        var check = new TransactionTemplate(transactions);
        check.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            var post = createPost();
            assertThatThrownBy(() -> check.execute(s -> mapper.selectStoredPostId(post.postId())))
                    .isInstanceOf(DataAccessException.class)
                    .rootCause().isInstanceOfSatisfying(SQLException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(3572)); // ER_LOCK_NOWAIT
            status.setRollbackOnly();
        });
    }

    @Test
    void withdrawalDuringUploadRejectsPostAndRemovesFiles() throws Exception {
        var entered = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var paused = new MockMultipartFile("images", "b.jpg", "image/jpeg", new byte[]{2}) {
            @Override
            public InputStream getInputStream() throws IOException {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                entered.countDown();
                await(resume);
                return super.getInputStream();
            }
        };
        var before = files();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var result = executor.submit(() -> commands.createPost(701, REQUEST, List.of(IMAGE, paused)));
            try {
                await(entered);
                accounts.withdraw(701, "test-password");
            } finally {
                resume.countDown();
            }
            assertThatThrownBy(() -> result.get(10, TimeUnit.SECONDS))
                    .satisfies(ex -> assertError(ex.getCause(), ErrorCode.COMMON_UNAUTHORIZED));
        }
        assertThat(files()).containsExactlyInAnyOrderElementsOf(before);
        assertThat(postCount()).isZero();
    }

    @Test
    void concurrentLikesAreUniqueAndCountsReflectSerializedWrites() throws Exception {
        long id = createPost().postId();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = new CountDownLatch(1);
            var first = executor.submit(() -> { await(start); return commands.likePost(701, id); });
            var other = executor.submit(() -> { await(start); return commands.likePost(702, id); });
            var duplicate = executor.submit(() -> { await(start); return commands.likePost(702, id); });
            start.countDown();
            var counts = List.of(first.get(10, TimeUnit.SECONDS).likeCount(),
                    other.get(10, TimeUnit.SECONDS).likeCount(), duplicate.get(10, TimeUnit.SECONDS).likeCount());
            assertThat(counts).containsOnly(1L, 2L).contains(1L, 2L);
        }
        assertThat(feed.getPost(702, id).likeCount()).isEqualTo(2);
        assertThat(commands.unlikePost(702, id)).isEqualTo(new PostLikeResponse(id, false, 1));
        assertThat(commands.unlikePost(702, id)).isEqualTo(new PostLikeResponse(id, false, 1));
    }

    @Test
    void pendingDeleteBlocksEditAndLikeChangesUntilNotFound() throws Exception {
        long id = createPost().postId();
        var deleted = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var deletion = executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                commands.deletePost(701, id);
                deleted.countDown();
                await(commit);
            }));
            await(deleted);
            var edit = executor.submit(() -> commands.updatePost(701, id, "수정"));
            var like = executor.submit(() -> commands.likePost(702, id));
            var unlike = executor.submit(() -> commands.unlikePost(702, id));
            try {
                for (var result : List.of(edit, like, unlike)) {
                    assertThatThrownBy(() -> result.get(250, TimeUnit.MILLISECONDS))
                            .isInstanceOf(TimeoutException.class);
                }
            } finally {
                commit.countDown();
            }
            deletion.get(10, TimeUnit.SECONDS);
            for (var result : List.of(edit, like, unlike)) {
                assertThatThrownBy(() -> result.get(10, TimeUnit.SECONDS))
                        .satisfies(ex -> assertError(ex.getCause(), ErrorCode.FEED_POST_NOT_FOUND));
            }
        }
        assertThat(jdbc.queryForObject("SELECT content FROM posts WHERE id = ?", String.class, id)).isEqualTo("제주");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM post_likes WHERE post_id = ?", Long.class, id)).isZero();
    }

    @Test
    void ownerChangesWaitForWithdrawalBeforeLockingPost() throws Exception {
        long id = createPost().postId();
        var userDeleted = new CountDownLatch(1);
        var deletePosts = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            // 탈퇴 트랜잭션에서 회원 삭제와 게시물 일괄 삭제 사이에 경합시킨다.
            var withdrawing = executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(s -> {
                jdbc.update("UPDATE users SET deleted_at = NOW() WHERE id = 701");
                userDeleted.countDown();
                await(deletePosts);
                withdrawal.deletePostsOnWithdraw(701);
            }));
            await(userDeleted);
            var edit = executor.submit(() -> commands.updatePost(701, id, "수정"));
            var delete = executor.submit(() -> commands.deletePost(701, id));
            try {
                for (var result : List.of(edit, delete)) {
                    assertThatThrownBy(() -> result.get(250, TimeUnit.MILLISECONDS))
                            .isInstanceOf(TimeoutException.class);
                }
            } finally {
                deletePosts.countDown();
            }
            withdrawing.get(10, TimeUnit.SECONDS);
            for (var result : List.of(edit, delete)) {
                assertThatThrownBy(() -> result.get(10, TimeUnit.SECONDS))
                        .satisfies(ex -> assertError(ex.getCause(), ErrorCode.COMMON_UNAUTHORIZED));
            }
        }
        assertThat(feed.getPostShareData(id).deleted()).isTrue();
        assertThatThrownBy(() -> commands.likePost(702, id))
                .satisfies(ex -> assertError(ex, ErrorCode.FEED_POST_NOT_FOUND));
    }

    private PostDetailResponse createPost() {
        return commands.createPost(701, REQUEST, List.of(IMAGE));
    }

    private void assertInvalidFile(String name, String type, int size, ErrorCode code) {
        var invalid = new MockMultipartFile("images", name, type, new byte[size]);
        assertThatThrownBy(() -> commands.createPost(701, REQUEST, List.of(IMAGE, invalid)))
                .satisfies(ex -> assertError(ex, code));
    }

    private long postCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM posts WHERE author_id = 701", Long.class);
    }

    private Path path(DetailImage image) {
        return uploads.resolve(image.imageUrl().substring("/uploads/".length()));
    }

    private List<Path> files() throws IOException {
        try (var paths = Files.walk(uploads)) {
            return paths.filter(Files::isRegularFile).toList();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(15, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
    }

    private static void assertError(Throwable ex, ErrorCode code) {
        assertThat(ex).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }
}
