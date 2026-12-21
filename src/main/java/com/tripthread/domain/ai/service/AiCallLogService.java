package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.enums.AiCallType;

public interface AiCallLogService {
    long start(AiCallType type, String model);

    void succeed(long id, String model, int durationMs);

    void fail(long id, int durationMs, boolean timeout, String reason);
}
