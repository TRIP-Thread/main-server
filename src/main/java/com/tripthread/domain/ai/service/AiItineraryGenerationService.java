package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.dto.response.AiItineraryDetailResponse;

public interface AiItineraryGenerationService {

    AiItineraryDetailResponse generate(Long tripId, Long userId, Long baseItineraryId, String userPrompt);
}
