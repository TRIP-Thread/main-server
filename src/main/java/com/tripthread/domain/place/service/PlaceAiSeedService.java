package com.tripthread.domain.place.service;

import com.tripthread.domain.place.dto.SeedPlace;
import java.util.List;

public interface PlaceAiSeedService {
    List<SeedPlace> findMissingSummaries();

    boolean saveInitialSummary(long placeId, String text, String model);

    List<SeedPlace> findFeedCandidates();

    void lockFeedSelection(List<SeedPlace> selection);
}
