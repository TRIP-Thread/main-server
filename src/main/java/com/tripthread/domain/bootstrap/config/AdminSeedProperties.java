package com.tripthread.domain.bootstrap.config;

import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;

@Profile("bootstrap")
@ConditionalOnProperty(name = "app.bootstrap.target", havingValue = "admin")
@ConfigurationProperties("app.bootstrap.admin")
public record AdminSeedProperties(
        @NotBlank @Email @Size(max = 255) String email,
        String password,
        @NotBlank @Size(max = 50) String nickname
) {
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int BCRYPT_MAX_BYTES = 72;

    // 바인딩 오류에 거부된 비밀번호가 포함되지 않도록 실행 전에 값 없이 진단한다.
    public void validate(Validator validator) {
        if (!validator.validateProperty(this, "email").isEmpty() || email.codePoints().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("app.bootstrap.admin.email에 255자 이하의 유효한 이메일을 지정하세요.");
        }
        if (password == null || password.codePointCount(0, password.length()) < MIN_PASSWORD_LENGTH
                || password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new IllegalArgumentException("app.bootstrap.admin.password는 8자 이상, UTF-8 기준 72바이트 이하여야 합니다.");
        }
        if (!validator.validateProperty(this, "nickname").isEmpty()) {
            throw new IllegalArgumentException("app.bootstrap.admin.nickname은 필수이며 공백만 입력하거나 50자를 초과할 수 없습니다.");
        }
    }

    @Override
    public String toString() {
        return "AdminSeedProperties[redacted]";
    }
}
