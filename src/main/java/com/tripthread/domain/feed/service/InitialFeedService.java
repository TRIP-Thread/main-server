package com.tripthread.domain.feed.service;

import com.tripthread.domain.feed.domain.InitialFeedPlan.Image;
import com.tripthread.domain.feed.domain.InitialFeedPlan.Slot;
import com.tripthread.domain.place.dto.SeedPlace;
import java.util.List;

public interface InitialFeedService {
    List<Image> findExistingAiFeeds();

    boolean saveInitialFeed(Slot slot, List<SeedPlace> selection, String content);
}
