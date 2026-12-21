package com.tripthread.domain.ai.service;

import com.tripthread.domain.place.dto.SeedPlace;
import java.util.List;

public interface AiContentGenerationService {
    record Content(String text, String model) {}

    String configuredModel();

    Content generatePlaceSummary(SeedPlace place);

    Content generateInitialFeed(List<SeedPlace> places);
}
