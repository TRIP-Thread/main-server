package com.tripthread.domain.bootstrap;

import com.tripthread.domain.ai.enums.AiCallType;
import com.tripthread.domain.ai.service.AiContentGenerationService;
import com.tripthread.domain.bootstrap.config.BootstrapProperties;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.service.PlaceAiSeedService;
import java.util.Arrays;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("bootstrap")
@ConditionalOnProperty(name = "app.bootstrap.target", havingValue = "summaries")
@RequiredArgsConstructor
public class InitialPlaceSummarySeeder implements ApplicationRunner {
    private final BootstrapProperties settings;
    private final PlaceAiSeedService places;
    private final AiContentGenerationService ai;
    private final AiSeedBatch batch;

    @Override
    public void run(ApplicationArguments args) {
        var options = settings.summaries();
        var missing = places.findMissingSummaries();
        var targets = options.sample() ? Arrays.stream(PlaceCategory.values())
                .flatMap(category -> missing.stream().filter(p -> p.category() == category).limit(2)).toList() : missing;
        batch.run(AiCallType.PLACE_SUMMARY, options, targets, p -> Long.toString(p.id()), ai::generatePlaceSummary,
                (p, result) -> places.saveInitialSummary(p.id(), result.text(), result.model()));
    }
}
