package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.dto.AiItinerarySnapshot;
import com.tripthread.domain.ai.mapper.AiItineraryMapper;
import com.tripthread.domain.ai.mapper.AiItineraryMapper.ItineraryRow;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AiItineraryServiceImpl implements AiItineraryService {

    private final AiItineraryMapper mapper;

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AiItinerarySnapshot getItinerarySnapshot(Long tripId, Long aiItineraryId) {
        ItineraryRow row = mapper.selectById(tripId, aiItineraryId)
                .orElseThrow(() -> new BusinessException(ErrorCode.AI_ITINERARY_NOT_FOUND));
        return new AiItinerarySnapshot(row.aiItineraryId(), row.tripId(), row.status(), row.totalDays(),
                mapper.selectPlacements(tripId, aiItineraryId));
    }
}
