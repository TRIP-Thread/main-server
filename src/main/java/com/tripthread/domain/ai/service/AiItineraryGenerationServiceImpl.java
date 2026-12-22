package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.dto.GeneratedItinerary;
import com.tripthread.domain.ai.dto.response.AiItineraryDetailResponse;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class AiItineraryGenerationServiceImpl implements AiItineraryGenerationService {

    private final AiGenerationTransactions transactions;
    private final ItineraryModelClient client;
    private final OpenAiChatProperties chatProperties;

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public AiItineraryDetailResponse generate(Long tripId, Long userId, Long baseItineraryId, String userPrompt) {
        GenerationRun run;
        try {
            run = transactions.start(tripId, userId, baseItineraryId, userPrompt, chatProperties.getModel(),
                    System.nanoTime());
        } catch (TransactionTimedOutException | QueryTimeoutException ex) {
            throw new BusinessException(ErrorCode.AI_GENERATION_TIMEOUT);
        }
        try {
            return transactions.complete(run, generateWithinDeadline(run));
        } catch (RuntimeException ex) {
            ErrorCode error = classify(ex);
            recordFailure(run, error);
            throw new BusinessException(error);
        }
    }

    private void recordFailure(GenerationRun run, ErrorCode error) {
        // 요청 스레드의 인터럽트나 기한 만료와 독립적으로 기록한다. 남은 RUNNING은 다음 요청에서 만료된다.
        Thread writer = Thread.startVirtualThread(() -> {
            try {
                transactions.fail(run, error);
            } catch (RuntimeException ex) {
                log.warn("AI 일정 호출 로그를 갱신하지 못했습니다. callId={} code={} exception={}",
                        run.callId(), error, ex.getClass().getSimpleName());
            }
        });
        try {
            long waitNanos = Math.min(run.responseNanosLeft(),
                    TimeUnit.SECONDS.toNanos(AiGenerationTransactions.FAILURE_TIMEOUT_SECONDS));
            if (waitNanos > 0) {
                TimeUnit.NANOSECONDS.timedJoin(writer, waitNanos);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private GeneratedItinerary generateWithinDeadline(GenerationRun run) {
        run.remaining();
        // 작업 스레드에는 조회와 검증만 맡긴다. 인터럽트를 무시한 늦은 응답도 저장 경로에 접근할 수 없다.
        var task = new FutureTask<>(() -> client.generate(run));
        Thread.startVirtualThread(task);
        try {
            return task.get(run.remaining().toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException ex) {
            throw new BusinessException(ErrorCode.AI_GENERATION_TIMEOUT);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.AI_GENERATION_TIMEOUT);
        } catch (ExecutionException ex) {
            throw new BusinessException(classify(ex.getCause()));
        } finally {
            task.cancel(true);
        }
    }

    private ErrorCode classify(Throwable ex) {
        if (ex instanceof TransactionTimedOutException || ex instanceof QueryTimeoutException) {
            return ErrorCode.AI_GENERATION_TIMEOUT;
        }
        if (ex instanceof BusinessException business) {
            return switch (business.getErrorCode()) {
                case TRIP_FORBIDDEN, TRIP_NOT_FOUND, AI_ITINERARY_NOT_FOUND, AI_GENERATION_TIMEOUT ->
                        business.getErrorCode();
                default -> ErrorCode.AI_GENERATION_FAILED;
            };
        }
        return ex instanceof RuntimeException runtime && AiGenerationFailure.classify(runtime).timeout()
                ? ErrorCode.AI_GENERATION_TIMEOUT : ErrorCode.AI_GENERATION_FAILED;
    }
}
