package com.tripthread.domain.bootstrap;

import com.tripthread.domain.ai.enums.AiCallType;
import com.tripthread.domain.ai.service.AiCallLogService;
import com.tripthread.domain.ai.service.AiContentGenerationService;
import com.tripthread.domain.ai.service.AiContentGenerationService.Content;
import com.tripthread.domain.ai.service.AiGenerationFailure;
import com.tripthread.domain.bootstrap.config.BootstrapProperties.Options;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Component
@Profile("bootstrap")
@RequiredArgsConstructor
class AiSeedBatch {
    private final AiCallLogService logs;
    private final AiContentGenerationService ai;
    private final PlatformTransactionManager transactions;

    <T> void run(AiCallType type, Options options, List<T> targets, Function<T, String> ids,
                 Function<T, Content> generate, BiPredicate<T, Content> save) {
        var resultTx = new TransactionTemplate(transactions);
        resultTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        int success = 0;
        int skipped = 0;
        int failed = 0;
        try {
            for (T target : targets.stream().limit(options.limit()).toList()) {
                String key = ids.apply(target);
                long callId = logs.start(type, ai.configuredModel());
                long start = System.nanoTime();
                try {
                    Content content = generate.apply(target);
                    int duration = elapsed(start);
                    boolean saved = Boolean.TRUE.equals(resultTx.execute(status -> {
                        boolean applied = options.sample() || save.test(target, content);
                        logs.succeed(callId, content.model(), duration);
                        return applied;
                    }));
                    if (options.sample()) {
                        log.info("sample {} places={} call={} {}", type, key, callId, content.text());
                    }
                    if (saved) {
                        success++;
                    } else {
                        skipped++;
                    }
                } catch (AiGenerationFailure e) {
                    failed++;
                    logs.fail(callId, elapsed(start), e.timeout(), e.getMessage());
                    log.warn("{} places={} call={} reason={}", type, key, callId, e.getMessage());
                    if (e.stop() || Thread.currentThread().isInterrupted()) {
                        throw new IllegalStateException("AI 작업 중단: " + e.getMessage());
                    }
                } catch (RuntimeException e) {
                    failed++;
                    String reason = "처리 실패 (" + e.getClass().getSimpleName() + ")";
                    logs.fail(callId, elapsed(start), false, reason);
                    throw new IllegalStateException("AI 작업 중단 places=" + key + " call=" + callId + " " + reason);
                }
            }
        } finally {
            log.info("{} mode={} targets={} success={} skipped={} failed={} unprocessed={}",
                    type, options.mode(), targets.size(), success, skipped, failed,
                    targets.size() - success - skipped - failed);
        }
    }

    private static int elapsed(long start) {
        return Math.toIntExact(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
    }
}
