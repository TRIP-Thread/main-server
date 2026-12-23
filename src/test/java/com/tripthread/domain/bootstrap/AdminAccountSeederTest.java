package com.tripthread.domain.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.bootstrap.config.AdminSeedProperties;
import com.tripthread.domain.user.service.AdminUserSeedService;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(OutputCaptureExtension.class)
class AdminAccountSeederTest {
    private static final ValidatorFactory VALIDATORS = Validation.buildDefaultValidatorFactory();
    private static final String EMAIL = "a@" + ("b".repeat(62) + ".").repeat(3) + "c".repeat(60) + ".org";
    private static final String NICKNAME = "가".repeat(50);
    private static final String PASSWORD = "😀".repeat(8);
    private static final String HASH = "test-encoded-value";

    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final AdminUserSeedService users = mock(AdminUserSeedService.class);

    @AfterAll
    static void closeValidators() {
        VALIDATORS.close();
    }

    static Stream<Arguments> invalidSettings() {
        return Stream.of(
                Stream.of(null, " ", "invalid", "a b@example.org", "\"a b\"@example.org", "a" + EMAIL)
                        .map(value -> Arguments.of(new AdminSeedProperties(value, PASSWORD, NICKNAME), "email")),
                Stream.of(null, "", "😀".repeat(7), "가".repeat(24) + "a")
                        .map(value -> Arguments.of(new AdminSeedProperties(EMAIL, value, NICKNAME), "password")),
                Stream.of(null, "  ", NICKNAME + "가")
                        .map(value -> Arguments.of(new AdminSeedProperties(EMAIL, PASSWORD, value), "nickname"))
        ).flatMap(stream -> stream);
    }

    @ParameterizedTest(name = "rejects invalid {1} [{index}]")
    @MethodSource("invalidSettings")
    void rejectsBeforeEncodingOrWriting(AdminSeedProperties settings, String field, CapturedOutput output) {
        assertThatThrownBy(() -> runner(settings).run(null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("app.bootstrap.admin." + field)
                .hasNoCause().hasMessageNotContaining("😀").hasMessageNotContaining("가".repeat(24));
        assertThat(output.getAll()).doesNotContain("😀", "가".repeat(24));
        verifyNoInteractions(encoder, users);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void acceptsBoundariesAndReportsOnlyOutcome(boolean created, CapturedOutput output) {
        String password = created ? PASSWORD : "가".repeat(24);
        var settings = new AdminSeedProperties(EMAIL, password, NICKNAME);
        when(encoder.encode(password)).thenReturn(HASH);
        when(users.createAdminIfAbsent(EMAIL, HASH, NICKNAME)).thenReturn(created);

        runner(settings).run(null);

        verify(users).createAdminIfAbsent(EMAIL, HASH, NICKNAME);
        assertThat(settings.toString()).doesNotContain(password, EMAIL, NICKNAME);
        assertThat(output.getAll()).contains(created ? "result=created" : "result=skipped")
                .doesNotContain(password, HASH, EMAIL, NICKNAME);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void hidesSensitiveCausesOnStartupFailure(boolean encodingFailure, CapturedOutput output) {
        var settings = new AdminSeedProperties(EMAIL, PASSWORD, NICKNAME);
        if (encodingFailure) {
            when(encoder.encode(PASSWORD)).thenThrow(new IllegalArgumentException(PASSWORD));
        } else {
            when(encoder.encode(PASSWORD)).thenReturn(HASH);
            when(users.createAdminIfAbsent(EMAIL, HASH, NICKNAME)).thenThrow(new DataIntegrityViolationException(HASH));
        }
        assertThatThrownBy(() -> runner(settings).run(null)).isInstanceOf(IllegalStateException.class)
                .hasNoCause().hasMessageNotContaining(PASSWORD).hasMessageNotContaining(HASH);
        assertThat(output.getAll()).doesNotContain(PASSWORD, HASH, "ADMIN seed result=");
    }

    private AdminAccountSeeder runner(AdminSeedProperties settings) {
        return new AdminAccountSeeder(settings, VALIDATORS.getValidator(), encoder, users);
    }
}
