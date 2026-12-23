package com.tripthread.domain.place.service;

import com.tripthread.domain.place.dto.PlaceSeed;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface PlaceSeedService {

    Map<String, Long> applyBasicPlaces(List<PlaceSeed> places);

    Set<String> findDescribedIds(List<String> externalIds);

    void applyDescription(String externalId, String description);
}
