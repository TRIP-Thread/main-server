package com.tripthread.domain.bootstrap;

import com.tripthread.domain.bootstrap.config.AdminSeedProperties;
import com.tripthread.domain.user.service.AdminUserSeedService;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@Profile("bootstrap")
@ConditionalOnProperty(name = "app.bootstrap.target", havingValue = "admin")
@RequiredArgsConstructor
public class AdminAccountSeeder implements ApplicationRunner {
    private final AdminSeedProperties settings;
    private final Validator validator;
    private final PasswordEncoder passwordEncoder;
    private final AdminUserSeedService users;

    @Override
    public void run(ApplicationArguments args) {
        settings.validate(validator);
        String hash = encodePassword();
        try {
            boolean created = users.createAdminIfAbsent(settings.email(), hash, settings.nickname());
            log.info("ADMIN seed result={}", created ? "created" : "skipped");
        } catch (DataAccessException ex) {
            // 드라이버 예외의 SQL 파라미터를 기동 실패 로그로 전달하지 않는다.
            throw new IllegalStateException("ADMIN 계정 DB 처리 실패 (" + ex.getClass().getSimpleName() + ")");
        }
    }

    private String encodePassword() {
        try {
            return passwordEncoder.encode(settings.password());
        } catch (RuntimeException ex) {
            throw new IllegalStateException("ADMIN 비밀번호 해시 생성 실패 (" + ex.getClass().getSimpleName() + ")");
        }
    }
}
