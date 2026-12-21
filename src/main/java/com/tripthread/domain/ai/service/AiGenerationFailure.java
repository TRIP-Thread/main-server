package com.tripthread.domain.ai.service;

import com.openai.errors.OpenAIServiceException;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.io.InterruptedIOException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.TimeoutException;

public final class AiGenerationFailure extends BusinessException {
    private final boolean timeout;
    private final boolean stop;

    AiGenerationFailure(String reason, boolean timeout, boolean stop) {
        super(ErrorCode.COMMON_INTERNAL_ERROR, reason);
        this.timeout = timeout;
        this.stop = stop;
    }

    public boolean timeout() {
        return timeout;
    }

    public boolean stop() {
        return stop;
    }

    // 공급자 예외 원문에는 인증 정보나 요청 본문이 포함될 수 있다.
    static AiGenerationFailure classify(RuntimeException error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof OpenAIServiceException response) {
                int code = response.statusCode();
                boolean timedOut = code == 408 || code == 504;
                return new AiGenerationFailure("AI HTTP " + code, timedOut, code < 500 && !timedOut);
            }
            if (cause instanceof InterruptedIOException || cause instanceof HttpTimeoutException
                    || cause instanceof TimeoutException) {
                return new AiGenerationFailure("AI 응답 시간 초과", true, false);
            }
        }
        return new AiGenerationFailure("AI 호출 실패 (" + error.getClass().getSimpleName() + ")", false, true);
    }
}
