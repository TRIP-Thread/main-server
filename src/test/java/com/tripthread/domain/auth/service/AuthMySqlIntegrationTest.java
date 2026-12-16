package com.tripthread.domain.auth.service;

import static com.tripthread.domain.auth.enums.EmailVerificationPurpose.PASSWORD_RESET;
import static com.tripthread.domain.auth.enums.EmailVerificationPurpose.SIGNUP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.doAnswer;

import com.tripthread.domain.auth.dto.AuthSession;
import com.tripthread.domain.auth.dto.request.LoginRequest;
import com.tripthread.domain.auth.dto.request.PasswordResetRequest;
import com.tripthread.domain.auth.dto.request.SignupRequest;
import com.tripthread.domain.auth.dto.response.SignupResponse;
import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.JwtTokenProvider;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

// Run against a disposable auth3_it_* MySQL schema initialized from db/schema.sql.
@Tag("integration")
@EnabledIfEnvironmentVariable(named = "AUTH_IT_DB_URL", matches = "jdbc:mysql://[^/]+/auth3_it_[a-z0-9]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=auth-integration-test-secret-with-at-least-32-bytes",
        "spring.ai.openai.api-key=auth-integration-test",
        "app.storage.upload-dir=./target/test-uploads"
})
class AuthMySqlIntegrationTest {

    private static final String OLD_PASSWORD = "old password";
    private static final String NEW_PASSWORD = "new password";
    private static final String CODE = "012345";

    @Autowired
    private AuthService authService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private TransactionTemplate transactions;

    @MockitoSpyBean
    private PasswordEncoder passwordEncoder;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("AUTH_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("AUTH_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("AUTH_IT_DB_PASSWORD"));
    }

    @Test
    void concurrentSignupsWithOneNicknameCommitOneAccountAndConsumeOneProof() throws Exception {
        String nickname = UUID.randomUUID().toString();
        String first = newEmail();
        String second = newEmail();
        String firstProof = verifyEmail(first, SIGNUP);
        String secondProof = verifyEmail(second, SIGNUP);

        assertThat(race(
                () -> catchThrowable(() -> signUp(first, nickname, firstProof)),
                () -> catchThrowable(() -> signUp(second, nickname, secondProof))))
                .anyMatch(result -> result == null)
                .anySatisfy(result -> assertError(result, ErrorCode.USER_NICKNAME_ALREADY_EXISTS));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE nickname = ?", Integer.class, nickname))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM email_verification_codes
                WHERE email IN (?, ?) AND purpose = 'SIGNUP' AND used_at IS NOT NULL
                """, Integer.class, first, second)).isEqualTo(1);
    }

    @Test
    void signupBindsProofToTheVerifiedAddressDespiteCaseInsensitiveEmailComparison() {
        String email = newEmail();
        String proof = verifyEmail(email, SIGNUP);
        String alias = email.replace("@example.com", "@EXAMPLE.COM");

        assertError(catchThrowable(() -> signUp(alias, "alias", proof)), ErrorCode.AUTH_EMAIL_NOT_VERIFIED);

        assertThat(signUp(email, UUID.randomUUID().toString(), proof).email()).isEqualTo(email);
    }

    @Test
    void concurrentReissuesCreateOneReplacementAndCannotReplayTheOriginal() throws Exception {
        LoginRequest login = registeredLogin();
        AuthSession session = authService.login(login);

        assertThat(race(
                () -> catchThrowable(() -> authService.reissue(session.refreshToken())),
                () -> catchThrowable(() -> authService.reissue(session.refreshToken()))))
                .anyMatch(result -> result == null)
                .anySatisfy(result -> assertError(result, ErrorCode.AUTH_REFRESH_TOKEN_INVALID));
        assertThat(activeRefreshTokens(session.user().userId())).isEqualTo(1);
        assertThat(isRevoked(session.refreshToken())).isTrue();
    }

    @Test
    void logoutRevokesOnlyAnOwnedTokenAndRemainsIdempotent() {
        AuthSession first = authService.login(registeredLogin());
        AuthSession second = authService.login(registeredLogin());

        authService.logout(first.user().userId(), second.refreshToken());
        assertThat(isRevoked(second.refreshToken())).isFalse();

        authService.logout(first.user().userId(), first.refreshToken());
        authService.logout(first.user().userId(), first.refreshToken());

        assertThat(isRevoked(first.refreshToken())).isTrue();
        assertThat(isRevoked(second.refreshToken())).isFalse();
        assertError(catchThrowable(() -> authService.reissue(first.refreshToken())), ErrorCode.AUTH_REFRESH_TOKEN_INVALID);
    }

    @Test
    void passwordResetSerializesWithLoginAndRevokesAllIssuedRefreshTokens() throws Exception {
        LoginRequest login = registeredLogin();
        AuthSession existing = authService.login(login);
        String proof = verifyEmail(login.email(), PASSWORD_RESET);

        var results = race(
                () -> catchThrowable(() -> authService.login(login)),
                () -> catchThrowable(() -> authService.resetPassword(
                        new PasswordResetRequest(login.email(), NEW_PASSWORD, NEW_PASSWORD, proof))));

        assertThat(results.get(1)).isNull();
        if (results.getFirst() != null) {
            assertError(results.getFirst(), ErrorCode.AUTH_INVALID_CREDENTIALS);
        }
        assertThat(activeRefreshTokens(existing.user().userId())).isZero();
        assertThat(isRevoked(existing.refreshToken())).isTrue();
        assertError(catchThrowable(() -> authService.login(login)), ErrorCode.AUTH_INVALID_CREDENTIALS);
        assertThat(authService.login(new LoginRequest(login.email(), NEW_PASSWORD)).user().userId())
                .isEqualTo(existing.user().userId());
        assertError(catchThrowable(() -> authService.resetPassword(
                new PasswordResetRequest(login.email(), OLD_PASSWORD, OLD_PASSWORD, proof))),
                ErrorCode.AUTH_EMAIL_NOT_VERIFIED);
    }

    @Test
    void bcryptCheckLeavesTheAccountUnlockedAndCannotUseAnOldHashAfterReset() throws Exception {
        LoginRequest login = registeredLogin();
        AuthSession existing = authService.login(login);
        long userId = existing.user().userId();
        String proof = verifyEmail(login.email(), PASSWORD_RESET);
        String originalHash = jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, userId);
        var passwordCheckStarted = new CountDownLatch(1);
        var resumeLogin = new CountDownLatch(1);
        doAnswer(invocation -> {
            passwordCheckStarted.countDown();
            assertThat(resumeLogin.await(10, TimeUnit.SECONDS)).isTrue();
            return invocation.callRealMethod();
        }).when(passwordEncoder).matches(OLD_PASSWORD, originalHash);

        try (var executor = Executors.newSingleThreadExecutor()) {
            var oldLogin = executor.submit(() -> catchThrowable(() -> authService.login(login)));
            try {
                assertThat(passwordCheckStarted.await(10, TimeUnit.SECONDS)).isTrue();
                transactions.executeWithoutResult(status -> {
                    Long lockedId = jdbc.queryForObject("SELECT id FROM users WHERE id = ? FOR UPDATE NOWAIT",
                            Long.class, userId);
                    assertThat(lockedId).isEqualTo(userId);
                    authService.resetPassword(new PasswordResetRequest(login.email(), NEW_PASSWORD, NEW_PASSWORD, proof));
                });
            } finally {
                resumeLogin.countDown();
            }
            assertError(oldLogin.get(10, TimeUnit.SECONDS), ErrorCode.AUTH_INVALID_CREDENTIALS);
        }
        assertThat(activeRefreshTokens(userId)).isZero();
        assertThat(authService.login(new LoginRequest(login.email(), NEW_PASSWORD)).user().userId()).isEqualTo(userId);
    }

    @Test
    void withdrawnAccountReissueCommitsRevocationBeforeReturningUnauthorized() {
        AuthSession session = authService.login(registeredLogin());
        jdbc.update("UPDATE users SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", session.user().userId());

        assertError(catchThrowable(() -> authService.reissue(session.refreshToken())), ErrorCode.AUTH_WITHDRAWN_USER);

        assertThat(isRevoked(session.refreshToken())).isTrue();
        assertThat(activeRefreshTokens(session.user().userId())).isZero();
    }

    @Test
    void rotationRollsBackBothTokenWritesIfTheTransactionFails() {
        AuthSession session = authService.login(registeredLogin());

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
            authService.reissue(session.refreshToken());
            throw new IllegalStateException("force rollback");
        })).isInstanceOf(IllegalStateException.class).hasMessage("force rollback");

        assertThat(isRevoked(session.refreshToken())).isFalse();
        assertThat(activeRefreshTokens(session.user().userId())).isEqualTo(1);
        assertThat(authService.reissue(session.refreshToken()).refreshToken()).isNotEqualTo(session.refreshToken());
    }

    private LoginRequest registeredLogin() {
        String email = newEmail();
        signUp(email, UUID.randomUUID().toString(), verifyEmail(email, SIGNUP));
        return new LoginRequest(email, OLD_PASSWORD);
    }

    private SignupResponse signUp(String email, String nickname, String proof) {
        return authService.signup(new SignupRequest(email, OLD_PASSWORD, OLD_PASSWORD, nickname, proof));
    }

    private String newEmail() {
        return UUID.randomUUID() + "@example.com";
    }

    private String verifyEmail(String email, EmailVerificationPurpose purpose) {
        jdbc.update("""
                INSERT INTO email_verification_codes (email, purpose, code_hash, expires_at)
                VALUES (?, ?, ?, CURRENT_TIMESTAMP + INTERVAL 5 MINUTE)
                """, email, purpose.name(), jwtTokenProvider.sha256Hex(CODE));
        return authService.verifyEmailVerification(email, purpose, CODE).verificationToken();
    }

    private int activeRefreshTokens(long userId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ?
                AND revoked_at IS NULL AND expires_at > CURRENT_TIMESTAMP
                """, Integer.class, userId);
    }

    private boolean isRevoked(String token) {
        return jdbc.queryForObject("SELECT revoked_at IS NOT NULL FROM refresh_tokens WHERE token_hash = ?",
                Boolean.class, jwtTokenProvider.sha256Hex(token));
    }

    private List<Throwable> race(Callable<Throwable> first, Callable<Throwable> second) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var firstResult = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return first.call();
            });
            var secondResult = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return second.call();
            });
            return Arrays.asList(firstResult.get(15, TimeUnit.SECONDS), secondResult.get(15, TimeUnit.SECONDS));
        }
    }

    private void assertError(Throwable error, ErrorCode code) {
        assertThat(error).isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(code));
    }
}
