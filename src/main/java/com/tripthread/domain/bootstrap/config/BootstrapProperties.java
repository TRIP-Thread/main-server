package com.tripthread.domain.bootstrap.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;

@Profile("bootstrap")
@ConfigurationProperties("app.bootstrap")
public record BootstrapProperties(Target target, Options summaries, Options feeds) {

    public enum Target { PLACES, SUMMARIES, FEEDS, ADMIN }
    public enum Mode { SAMPLE, FULL }

    public record Options(Mode mode, Integer maxRequests) {
        public Options {
            if (mode == null || (maxRequests != null && maxRequests < 0)) {
                throw new IllegalArgumentException("AI 실행 모드와 호출 상한을 확인하세요.");
            }
        }

        public boolean sample() {
            return mode == Mode.SAMPLE;
        }

        public int limit() {
            return maxRequests == null ? Integer.MAX_VALUE : maxRequests;
        }
    }

    public BootstrapProperties {
        if ((target == Target.SUMMARIES && summaries == null) || (target == Target.FEEDS && feeds == null)) {
            throw new IllegalArgumentException("선택한 AI 작업에 sample 또는 full 모드를 지정하세요.");
        }
    }
}
