package com.tripthread.domain.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.tripthread.domain.ai.service.AiContentGenerationService;
import com.tripthread.domain.bootstrap.client.TourApiClient;
import com.tripthread.domain.bootstrap.config.BootstrapProperties;
import com.tripthread.domain.bootstrap.config.PlaceSeedProperties;
import com.tripthread.domain.feed.service.InitialFeedService;
import com.tripthread.domain.place.service.PlaceAiSeedService;
import com.tripthread.domain.place.service.PlaceSeedService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class BootstrapTargetTest {
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({BootstrapProperties.class, PlaceSeedProperties.class})
    static class Settings {}

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(Settings.class, TourApiPlaceSeeder.class, InitialPlaceSummarySeeder.class,
                    InitialAiFeedSeeder.class)
            .withBean(AiSeedBatch.class, () -> mock(AiSeedBatch.class))
            .withBean(AiContentGenerationService.class, () -> mock(AiContentGenerationService.class))
            .withBean(PlaceAiSeedService.class, () -> mock(PlaceAiSeedService.class))
            .withBean(InitialFeedService.class, () -> mock(InitialFeedService.class))
            .withBean(PlaceSeedService.class, () -> mock(PlaceSeedService.class))
            .withBean(TourApiClient.class, () -> mock(TourApiClient.class));

    @Test
    void localNeverRegistersRunnersAndLegacyPlacesStillWorks() {
        context.withPropertyValues("spring.profiles.active=local", "app.bootstrap.target=feeds",
                "app.bootstrap.feeds.mode=full").run(c -> assertThat(c).doesNotHaveBean(ApplicationRunner.class));
        context.withPropertyValues("spring.profiles.active=bootstrap", "app.bootstrap.places.mode=replay")
                .run(c -> assertThat(c).hasSingleBean(ApplicationRunner.class).hasSingleBean(TourApiPlaceSeeder.class));
    }

    @Test
    void aiTargetsAreExclusiveAndRequireMode() {
        var active = context.withPropertyValues("spring.profiles.active=bootstrap");
        active.withPropertyValues("app.bootstrap.target=summaries", "app.bootstrap.summaries.mode=sample")
                .run(c -> assertThat(c).hasSingleBean(ApplicationRunner.class).hasSingleBean(InitialPlaceSummarySeeder.class));
        active.withPropertyValues("app.bootstrap.target=feeds", "app.bootstrap.feeds.mode=full")
                .run(c -> assertThat(c).hasSingleBean(ApplicationRunner.class).hasSingleBean(InitialAiFeedSeeder.class));
        active.withPropertyValues("app.bootstrap.target=summaries").run(c -> assertThat(c).hasFailed());
        active.withPropertyValues("app.bootstrap.target=unknown").run(c -> assertThat(c).hasFailed());
    }
}
