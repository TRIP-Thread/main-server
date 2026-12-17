package com.tripthread.domain.bootstrap.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;

@Profile("bootstrap")
@ConfigurationProperties("app.bootstrap.places")
public record PlaceSeedProperties(
        Mode mode, Path directory, String regionCode, String cityCode, String region,
        List<String> types, int pageSize, Duration interval, Duration connectTimeout,
        Duration requestTimeout, int retries
) {
    public enum Mode { SAMPLE, COLLECT, RETRY, REPLAY }

    public void validate() throws IOException {
        if (mode == null || !"50".equals(regionCode) || !"130".equals(cityCode)
                || !"제주특별자치도 서귀포시".equals(region) || !List.of("12", "39").equals(types)
                || pageSize < 1 || pageSize > 100 || retries < 0 || retries > 2
                || interval == null || interval.compareTo(Duration.ofMillis(300)) < 0
                || connectTimeout == null || !connectTimeout.isPositive()
                || requestTimeout == null || !requestTimeout.isPositive()) {
            throw new IllegalArgumentException("서귀포시 수집 모드와 설정을 확인하세요.");
        }
        if (directory == null || !directory.isAbsolute() || directory.normalize().getParent() == null) {
            throw new IllegalArgumentException("회차 폴더의 절대 경로가 필요합니다.");
        }
        Path parent = directory.normalize();
        while (parent != null && Files.notExists(parent)) {
            parent = parent.getParent();
        }
        if (parent == null || !Files.isDirectory(parent) || !Files.isWritable(parent)) {
            throw new IllegalArgumentException("사용할 수 없는 회차 폴더입니다.");
        }
        for (Path p = parent.toRealPath(); p != null; p = p.getParent()) {
            if (Files.exists(p.resolve(".git"))) {
                throw new IllegalArgumentException("회차 폴더는 Git 저장소 밖에 지정하세요.");
            }
        }
    }
}
