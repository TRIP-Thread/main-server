package com.tripthread.domain.bootstrap;

import com.tripthread.domain.bootstrap.client.TourApiClient;
import com.tripthread.domain.bootstrap.client.TourApiResponse;
import com.tripthread.domain.bootstrap.client.TourApiResponse.Page;
import com.tripthread.domain.bootstrap.config.PlaceSeedProperties;
import com.tripthread.domain.bootstrap.config.PlaceSeedProperties.Mode;
import com.tripthread.domain.place.dto.PlaceSeed;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.service.PlaceSeedService;
import java.io.IOException;
import java.net.URI;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@Profile("bootstrap")
@RequiredArgsConstructor
public class TourApiPlaceSeeder implements ApplicationRunner {

    private final PlaceSeedProperties settings;
    private final TourApiClient client;
    private final PlaceSeedService places;
    private final TourApiPlaceNormalizer normalizer = new TourApiPlaceNormalizer();

    @Override
    public void run(ApplicationArguments args) throws Exception {
        settings.validate();
        try (var store = new TourApiSnapshotStore(settings)) {
            if (settings.mode() == Mode.SAMPLE) {
                sample(store);
            } else {
                seed(store);
            }
        } finally {
            log.info("TourAPI {} {}", settings.mode(), client.counts());
        }
    }

    private void seed(TourApiSnapshotStore store) throws IOException {
        boolean replay = settings.mode() == Mode.REPLAY;
        boolean retry = settings.mode() == Mode.RETRY;
        Set<String> failed = replay ? new HashSet<>() : store.failures();
        if (retry && failed.isEmpty()) {
            log.info("No detail failures to retry");
            return;
        }

        Map<String, PlaceSeed> candidates = loadPlaces(store);
        if (candidates.isEmpty() || !candidates.keySet().containsAll(failed)) {
            throw new IllegalStateException("유효한 목록과 실패 ID를 확인하세요.");
        }
        if (!retry) {
            Map<String, Long> saved = places.applyBasicPlaces(List.copyOf(candidates.values()));
            if (!saved.keySet().equals(candidates.keySet())) {
                throw new IllegalStateException("기본 정보 ID 대조 실패");
            }
            log.info("Basic committed={}", saved.size());
            if (!replay) {
                store.complete("basic");
            }
        }

        List<String> ids = List.copyOf(retry ? failed : candidates.keySet());
        Set<String> described = places.findDescribedIds(ids);
        int applied = 0;
        int empty = 0;
        int dbOnly = 0;
        int missing = 0;
        int processed = 0;
        try {
            for (String id : ids) {
                var saved = store.overview(id);
                if (described.contains(id)) {
                    if (saved.isEmpty() || normalizer.description(saved.get()).isBlank()) {
                        dbOnly++;
                    }
                } else if (saved.isEmpty() && replay) {
                    missing++;
                } else if (saved.isEmpty() && !retry && failed.contains(id)) {
                    // A previous failure requires an explicit retry.
                    processed++;
                    continue;
                } else {
                    String overview;
                    try {
                        overview = saved.isPresent() ? saved.get() : store.saveDetail(id, client.detail(id));
                    } catch (TourApiResponse.Invalid e) {
                        failed.add(id);
                        store.saveFailures(failed);
                        log.warn("Detail failed id={} reason={}", id, e.getMessage());
                        processed++;
                        continue;
                    }
                    String text = normalizer.description(overview);
                    if (text.isEmpty()) {
                        empty++;
                    } else {
                        places.applyDescription(id, text);
                        applied++;
                    }
                }
                if (failed.remove(id)) {
                    store.saveFailures(failed);
                }
                processed++;
            }
            if (!replay) {
                store.saveFailures(failed);
                if (!retry) {
                    store.complete("detail-pass");
                }
                if (failed.isEmpty() && store.completed("detail-pass")) {
                    store.complete("detail");
                }
            }
        } finally {
            log.info("Detail applied={} existing={} dbOnly={} empty={} missing={} failures={} unprocessed={}",
                    applied, described.size(), dbOnly, empty, missing, failed.size(), ids.size() - processed);
        }
    }

    private Map<String, PlaceSeed> loadPlaces(TourApiSnapshotStore store) throws IOException {
        Map<String, PlaceSeed> candidates = new LinkedHashMap<>();
        Set<String> verified = store.httpsHosts();
        Set<String> unchecked = new HashSet<>();
        for (String type : settings.types()) {
            Map<String, Integer> excluded = new LinkedHashMap<>();
            int duplicates = 0;
            int received = 0;
            int before = candidates.size();
            for (int number = 1; ; number++) {
                Page page = page(store, type, number);
                for (var item : page.items()) {
                    var result = normalizer.normalize(item, type, verified);
                    if (result.place() == null) {
                        excluded.merge(result.excluded(), 1, Integer::sum);
                        continue;
                    }
                    PlaceSeed place = result.place();
                    if (place.thumbnailUrl().startsWith("http:")) {
                        unchecked.add(URI.create(place.thumbnailUrl()).getHost());
                    }
                    var prior = candidates.putIfAbsent(place.externalId(), place);
                    if (prior != null) {
                        if (!prior.equals(place)) {
                            throw new IllegalStateException("중복 ID 기본 정보 충돌: " + place.externalId());
                        }
                        duplicates++;
                    }
                }
                received += page.items().size();
                if (received == page.total()) {
                    break;
                }
            }
            log.info("List type={} received={} excluded={} duplicates={} unique={}",
                    type, received, excluded, duplicates, candidates.size() - before);
        }
        if (!unchecked.isEmpty()) {
            log.warn("Unverified image hosts={}", unchecked);
        }
        return candidates;
    }

    private Page page(TourApiSnapshotStore store, String type, int number) throws IOException {
        var saved = store.page(type, number);
        if (saved.isPresent()) {
            return saved.get();
        }
        if (settings.mode() == Mode.REPLAY || settings.mode() == Mode.RETRY) {
            throw new IllegalStateException("목록 누락 또는 손상: " + type + "/" + number);
        }
        return store.savePage(type, number, client.list(type, number));
    }

    private void sample(TourApiSnapshotStore store) throws IOException, InterruptedException {
        var categories = EnumSet.noneOf(PlaceCategory.class);
        Set<String> checked = new HashSet<>(store.httpsHosts());
        for (String type : settings.types()) {
            int received = 0;
            for (int number = 1; ; number++) {
                Page page = page(store, type, number);
                for (var item : page.items()) {
                    PlaceSeed place = normalizer.normalize(item, type, Set.of()).place();
                    if (place == null) {
                        continue;
                    }
                    String image = place.thumbnailUrl();
                    String host = URI.create(image).getHost();
                    if (image.startsWith("http:") && checked.add(host)) {
                        boolean ok = TourApiImageProbe.supportsHttps(image, settings);
                        store.checkedHost(host, ok);
                        log.info("Image host={} HTTPS={}", host, ok);
                    }
                    if (categories.add(place.category())) {
                        String id = place.externalId();
                        var saved = store.overview(id);
                        String raw = saved.isPresent() ? saved.get() : store.saveDetail(id, client.detail(id));
                        log.info("Sample {} id={} overviewLength={}", place.category(), id,
                                normalizer.description(raw).length());
                    }
                }
                received += page.items().size();
                if (received == page.total() || categories.size() == PlaceCategory.values().length
                        || ("12".equals(type) && categories.contains(PlaceCategory.ATTRACTION))) {
                    break;
                }
            }
        }
        if (categories.size() != PlaceCategory.values().length) {
            throw new IllegalStateException("세 분류의 표본이 필요합니다.");
        }
        store.complete("sample");
    }
}
