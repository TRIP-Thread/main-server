package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.dto.request.SaveAiItineraryRequest;
import com.tripthread.domain.ai.dto.response.AiItineraryDetailResponse;
import com.tripthread.domain.ai.dto.response.AiItineraryListResponse;

public interface AiItineraryManagementService {

    AiItineraryDetailResponse saveItinerary(
            Long tripId, Long userId, Long aiItineraryId, SaveAiItineraryRequest request);

    AiItineraryListResponse getSavedItineraries(Long tripId, Long userId);

    AiItineraryDetailResponse getItinerary(Long tripId, Long userId, Long aiItineraryId);

    void deleteItinerary(Long tripId, Long userId, Long aiItineraryId);
}
