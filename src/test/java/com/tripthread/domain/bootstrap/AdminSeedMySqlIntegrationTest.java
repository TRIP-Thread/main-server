package com.tripthread.domain.bootstrap;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.doAnswer;

import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.mapper.UserMapper;
import com.tripthread.domain.user.service.AdminUserSeedService;
import com.tripthread.domain.user.service.UserService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "ADMIN_SEED_IT_DB_URL", matches = "jdbc:mysql://[^/]+/admin_seed_it_[a-z0-9_]+(\\?.*)?")
@ActiveProfiles("bootstrap")
@SpringBootTest(properties = {
        "app.bootstrap.target=admin",
        "app.jwt.secret=admin-seed-integration-test-key-with-at-least-32-bytes",
        "app.storage.upload-dir=./target/test-uploads"
})
class AdminSeedMySqlIntegrationTest {
    private static final String EMAIL = UUID.randomUUID() + "@example.org";
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final String NICKNAME = UUID.randomUUID().toString();

    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserService users;
    @Autowired private AdminUserSeedService admins;
    @Autowired private PasswordEncoder encoder;
    @MockitoSpyBean private UserMapper mapper;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("ADMIN_SEED_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("ADMIN_SEED_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("ADMIN_SEED_IT_DB_PASSWORD"));
        registry.add("app.bootstrap.admin.email", () -> EMAIL);
        registry.add("app.bootstrap.admin.password", () -> PASSWORD);
        registry.add("app.bootstrap.admin.nickname", () -> NICKNAME);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Schema {
        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE)
        ApplicationRunner prepareUsers(JdbcTemplate jdbc) {
            return args -> {
                assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("admin_seed_it_[a-z0-9_]+");
                String ddl = new ClassPathResource("db/schema.sql").getContentAsString(StandardCharsets.UTF_8);
                int start = ddl.indexOf("CREATE TABLE IF NOT EXISTS users (");
                jdbc.execute(ddl.substring(start, ddl.indexOf(';', start)));
            };
        }
    }

    @Test
    void startupCreatesUsableAdminAndRerunPreservesCredentials() {
        var original = users.findAuthAccountByEmail(EMAIL).orElseThrow();
        assertThat(original.role()).isEqualTo(UserRole.ADMIN);
        assertThat(original.withdrawn()).isFalse();
        assertThat(encoder.matches(PASSWORD, original.passwordHash())).isTrue();

        assertThat(admins.createAdminIfAbsent(EMAIL.toUpperCase(java.util.Locale.ROOT),
                encoder.encode(UUID.randomUUID().toString()), "changed")).isFalse();
        var current = users.findAuthAccountByEmail(EMAIL).orElseThrow();
        assertThat(current.id()).isEqualTo(original.id());
        assertThat(current.nickname()).isEqualTo(NICKNAME);
        assertThat(current.passwordHash().equals(original.passwordHash())).isTrue();
    }

    @Test
    void neverPromotesOrReusesWithdrawnAccounts() {
        String email = UUID.randomUUID() + "@example.org";
        String nickname = UUID.randomUUID().toString();
        String hash = encoder.encode(PASSWORD);
        jdbc.update("INSERT INTO users (email, password_hash, nickname) VALUES (?, ?, ?)", email, hash, nickname);
        assertThatThrownBy(() -> admins.createAdminIfAbsent(email, hash, nickname)).hasMessageContaining("USER");
        assertThat(users.findAuthAccountByEmail(email).orElseThrow().role()).isEqualTo(UserRole.USER);
        jdbc.update("UPDATE users SET deleted_at = NOW() WHERE email = ?", email);
        assertThatThrownBy(() -> admins.createAdminIfAbsent(email, hash, nickname)).hasMessageContaining("탈퇴");
        String fresh = UUID.randomUUID() + "@example.org";
        assertThatThrownBy(() -> admins.createAdminIfAbsent(fresh, hash, nickname)).hasMessageContaining("닉네임");
        assertThat(users.existsByEmailIncludingWithdrawn(fresh)).isFalse();
        assertThat(users.findAuthAccountByEmail(email).orElseThrow().withdrawn()).isTrue();
    }

    @Test
    void concurrentSeedsForSameEmailCreateOneAdminAndSkipTheOther() throws Exception {
        String email = UUID.randomUUID() + "@example.org";
        String nickname = UUID.randomUUID().toString();
        String hash = encoder.encode(PASSWORD);
        var checkedNickname = new CyclicBarrier(2);
        doAnswer(invocation -> {
            Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE nickname = ?", Integer.class, nickname);
            assertThat(count).isZero();
            checkedNickname.await(10, SECONDS);
            return false;
        }).when(mapper).existsByNicknameIncludingWithdrawn(nickname);

        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> admins.createAdminIfAbsent(email, hash, nickname));
            var second = pool.submit(() -> admins.createAdminIfAbsent(email, hash, nickname));
            assertThat(Arrays.asList(first.get(20, SECONDS), second.get(20, SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, email)).isOne();
    }

    @Test
    void concurrentSeedsCannotShareNickname() throws Exception {
        String nickname = UUID.randomUUID().toString();
        String hash = encoder.encode(PASSWORD);
        var start = new CyclicBarrier(2);
        Callable<Throwable> seed = () -> {
            String email = UUID.randomUUID() + "@example.org";
            start.await(5, SECONDS);
            return catchThrowable(() -> admins.createAdminIfAbsent(email, hash, nickname));
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(seed);
            var second = pool.submit(seed);
            assertThat(Arrays.asList(first.get(10, SECONDS), second.get(10, SECONDS))).containsNull()
                    .anySatisfy(error -> assertThat(error).isInstanceOfSatisfying(BusinessException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.USER_NICKNAME_ALREADY_EXISTS)));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE nickname = ?", Integer.class, nickname)).isOne();
    }
}
