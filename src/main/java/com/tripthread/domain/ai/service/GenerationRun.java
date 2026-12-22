package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.dto.AiItinerarySnapshot.Placement;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

record GenerationRun(
        long callId, Long userId, Long baseId, List<Placement> base, String prompt, PlanResponse plan,
        String model, long startedAt
) {
    static final Duration TIMEOUT = Duration.ofSeconds(30);
    // 마지막 기한 검사 이후의 커밋 또는 실패 상태 기록에 여유를 둔다.
    private static final Duration FINALIZATION_RESERVE = Duration.ofMillis(200);
    static final int RUNNING_TTL_SECONDS = (int) TIMEOUT.toSeconds() + 10;

    Long tripId() {
        return plan.tripId();
    }

    static Stream<PlanPlace> places(PlanResponse plan) {
        return Stream.concat(plan.candidates().stream(), plan.days().stream().flatMap(day -> day.places().stream()));
    }

    void checkCurrent(PlanResponse current) {
        if (!plan.equals(current)) {
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
        }
    }

    long responseNanosLeft() {
        return Math.max(0, TIMEOUT.toNanos() - (System.nanoTime() - startedAt));
    }

    Duration remaining() {
        long nanos = responseNanosLeft() - FINALIZATION_RESERVE.toNanos();
        if (nanos < TimeUnit.MILLISECONDS.toNanos(1) || Thread.currentThread().isInterrupted()) {
            throw new BusinessException(ErrorCode.AI_GENERATION_TIMEOUT);
        }
        return Duration.ofNanos(nanos);
    }

    int durationMillis() {
        return (int) Math.min(Integer.MAX_VALUE, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
    }
}
