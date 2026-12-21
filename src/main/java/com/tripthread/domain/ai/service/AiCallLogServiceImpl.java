package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.enums.AiCallType;
import com.tripthread.domain.ai.mapper.AiCallLogMapper;
import com.tripthread.domain.ai.mapper.AiCallLogMapper.NewCall;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("bootstrap")
@RequiredArgsConstructor
public class AiCallLogServiceImpl implements AiCallLogService {
    private final AiCallLogMapper mapper;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long start(AiCallType type, String model) {
        var call = new NewCall(type, model);
        mapper.insert(call);
        return call.getId();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void succeed(long id, String model, int durationMs) {
        checkUpdated(mapper.finish(id, "SUCCEEDED", model, durationMs, null));
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void fail(long id, int durationMs, boolean timeout, String reason) {
        checkUpdated(mapper.finish(id, timeout ? "TIMEOUT" : "FAILED", null, durationMs, reason));
    }

    private void checkUpdated(int count) {
        if (count != 1) {
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR, "AI 호출 로그 상태 변경 실패");
        }
    }
}
