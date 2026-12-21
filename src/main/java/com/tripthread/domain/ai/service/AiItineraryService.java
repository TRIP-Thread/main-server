package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.dto.AiItinerarySnapshot;

public interface AiItineraryService {

    /**
     * apply-ai 호출자가 활성 멤버를 검증한 뒤 사용한다.
     * 같은 방의 DRAFT 또는 SAVED 원본을 DAY, 방문 순서대로 반환한다.
     */
    AiItinerarySnapshot getItinerarySnapshot(Long tripId, Long aiItineraryId);
}
