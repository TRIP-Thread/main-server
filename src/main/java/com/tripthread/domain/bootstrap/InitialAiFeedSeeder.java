package com.tripthread.domain.bootstrap;

import com.tripthread.domain.ai.enums.AiCallType;
import com.tripthread.domain.ai.service.AiContentGenerationService;
import com.tripthread.domain.bootstrap.config.BootstrapProperties;
import com.tripthread.domain.feed.service.InitialFeedService;
import com.tripthread.domain.place.dto.SeedPlace;
import com.tripthread.domain.place.service.PlaceAiSeedService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("bootstrap")
@ConditionalOnProperty(name = "app.bootstrap.target", havingValue = "feeds")
@RequiredArgsConstructor
public class InitialAiFeedSeeder implements ApplicationRunner {
    private final BootstrapProperties settings;
    private final PlaceAiSeedService places;
    private final InitialFeedService feeds;
    private final AiContentGenerationService ai;
    private final AiSeedBatch batch;

    @Override
    public void run(ApplicationArguments args) {
        var options = settings.feeds();
        var targets = new InitialFeedSelector().select(places.findFeedCandidates(),
                feeds.findExistingAiFeeds(), options.sample());
        batch.run(AiCallType.INITIAL_FEED, options, targets,
                s -> s.places().stream().map(SeedPlace::id).toList().toString(),
                s -> ai.generateInitialFeed(s.places()),
                (s, result) -> feeds.saveInitialFeed(s.slot(), s.places(), result.text()));
    }
}
