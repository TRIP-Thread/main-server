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

    Duration remaining() {
        long nanos = TIMEOUT.toNanos() - (System.nanoTime() - startedAt);
        if (nanos < TimeUnit.MILLISECONDS.toNanos(1) || Thread.currentThread().isInterrupted()) {
            throw new BusinessException(ErrorCode.AI_GENERATION_TIMEOUT);
        }
        return Duration.ofNanos(nanos);
    }

    int durationMillis() {
        return (int) Math.min(Integer.MAX_VALUE, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
    }
}
