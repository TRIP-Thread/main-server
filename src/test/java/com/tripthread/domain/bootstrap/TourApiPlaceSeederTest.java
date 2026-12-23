package com.tripthread.domain.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.bootstrap.client.TourApiClient;
import com.tripthread.domain.bootstrap.client.TourApiResponse;
import com.tripthread.domain.bootstrap.config.PlaceSeedProperties;
import com.tripthread.domain.bootstrap.config.PlaceSeedProperties.Mode;
import com.tripthread.domain.place.service.PlaceSeedService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class TourApiPlaceSeederTest {

    @TempDir Path temp;

    @Test
    void normalStartupDoesNotRegisterRunner() {
        try (var context = new AnnotationConfigApplicationContext(TourApiPlaceSeeder.class)) {
            assertThat(context.getBeansOfType(TourApiPlaceSeeder.class)).isEmpty();
        }
    }

    @Test
    void invalidModeFailsBinding() {
        var source = new MapConfigurationPropertySource();
        source.put("seed.mode", "unknown");
        assertThatThrownBy(() -> new Binder(source).bind("seed", Bindable.of(PlaceSeedProperties.class)))
                .hasMessageContaining("seed.mode");
    }

    @Test
    void rejectsMissingModeWrongRegionAndUnsafePathsBeforeWriting() throws Exception {
        Path run = temp.resolve("run");
        Path file = Files.createFile(temp.resolve("file"));
        Path repo = Files.createDirectory(temp.resolve("repo"));
        Files.createDirectory(repo.resolve(".git"));
        for (var invalid : List.of(settings(null, run, "130"), settings(Mode.SAMPLE, run, "131"),
                settings(Mode.SAMPLE, file, "130"), settings(Mode.SAMPLE, Path.of("."), "130"),
                settings(Mode.SAMPLE, repo.resolve("run"), "130"))) {
            assertThatThrownBy(() -> new TourApiPlaceSeeder(invalid, null, null).run(null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(run).doesNotExist();
        assertThat(repo.resolve("run")).doesNotExist();
    }

    private final PlaceSeedService service = mock(PlaceSeedService.class);
    private final TourApiClient client = mock(TourApiClient.class);

    private void run(Mode mode) throws Exception {
        new TourApiPlaceSeeder(settings(mode, temp, "130"), client, service).run(null);
    }

    private String page(String type, String... ids) {
        var items = Arrays.stream(ids).map(id -> TourApiPlaceNormalizerTest.item()
                .put("contentid", id).put("contenttypeid", type).toString()).toList();
        return """
                {"response":{"header":{"resultCode":"0000"},"body":{"items":{"item":%s},
                "totalCount":%d,"numOfRows":100,"pageNo":1}}}
                """.formatted(items, items.size());
    }

    private String detail(String id, String text) {
        return """
                {"response":{"header":{"resultCode":"0000"},"body":{"items":{"item":[
                {"contentid":"%s","overview":"%s"}]}}}}
                """.formatted(id, text);
    }

    private AtomicBoolean prepare() {
        when(client.list("12", 1)).thenReturn(page("12", "1"));
        when(client.list("39", 1)).thenReturn(page("39", "2", "3"));
        var committed = new AtomicBoolean();
        when(service.applyBasicPlaces(anyList())).thenAnswer(call -> {
            committed.set(true);
            return Map.of("1", 11L, "2", 12L, "3", 13L);
        });
        return committed;
    }

    @Test
    void commitsBasicsFirstAndRetriesOnlyTheRemainingFailures() throws Exception {
        var committed = prepare();
        var round = new AtomicInteger();
        when(client.detail(anyString())).thenAnswer(call -> {
            assertThat(committed).isTrue();
            String id = call.getArgument(0);
            if (round.get() == 0 || round.get() == 1 && id.equals("3")) {
                return "broken";
            }
            return detail(id, id.equals("2") ? "<br>" : "소개");
        });
        Path failures = temp.resolve("failed-content-ids.json");
        run(Mode.COLLECT);
        assertThat(Files.readString(failures)).isEqualTo("[\"1\",\"2\",\"3\"]");
        run(Mode.COLLECT);
        round.incrementAndGet();
        run(Mode.RETRY);
        assertThat(Files.readString(failures)).isEqualTo("[\"3\"]");
        round.incrementAndGet();
        run(Mode.RETRY);
        run(Mode.RETRY);
        assertThat(Files.readString(failures)).isEqualTo("[]");
        verify(client, times(2)).detail("1");
        verify(client, times(2)).detail("2");
        verify(client, times(3)).detail("3");
        verify(client).list("12", 1);
        verify(client).list("39", 1);
        verify(service, times(2)).applyDescription(anyString(), anyString());
    }

    @Test
    void resumesFromFileBeforeCommitAndFromDatabaseAfterCommit() throws Exception {
        prepare();
        when(client.detail("1")).thenReturn(detail("1", "소개"));
        when(client.detail("2")).thenThrow(new TourApiResponse.Stop("quota")).thenReturn(detail("2", ""));
        when(client.detail("3")).thenReturn(detail("3", "기타"));
        var first = new AtomicBoolean(true);
        doAnswer(call -> {
            if (first.getAndSet(false)) {
                throw new IllegalStateException("commit failed");
            }
            return null;
        }).when(service).applyDescription("1", "소개");
        assertThatThrownBy(() -> run(Mode.COLLECT)).hasMessage("commit failed");
        assertThat(temp.resolve("detail/1.json")).exists();
        assertThatThrownBy(() -> run(Mode.COLLECT)).hasMessage("quota");
        verify(client, never()).detail("3");
        when(service.findDescribedIds(anyList())).thenReturn(Set.of("1"));
        run(Mode.COLLECT);
        verify(client).detail("1");
        verify(service, times(2)).applyDescription("1", "소개");
        verify(client).detail("3");
        assertThat(Files.readString(temp.resolve("failed-content-ids.json"))).isEqualTo("[]");
    }

    @Test
    void replayRejectsMissingListsBeforeWritesAndNeverCallsTourApi() throws Exception {
        try (var store = new TourApiSnapshotStore(settings(Mode.COLLECT, temp, "130"))) {
            store.savePage("12", 1, page("12", "1"));
        }
        assertThatThrownBy(() -> run(Mode.REPLAY)).hasMessageContaining("목록 누락");
        verifyNoInteractions(service);
        try (var store = new TourApiSnapshotStore(settings(Mode.COLLECT, temp, "130"))) {
            store.savePage("39", 1, page("39", "2", "2"));
            store.saveDetail("2", detail("2", "소개"));
        }
        when(service.applyBasicPlaces(anyList())).thenReturn(Map.of("1", 11L, "2", 12L));
        run(Mode.REPLAY);
        verify(service).applyDescription("2", "소개");
        verify(client, never()).list(anyString(), anyInt());
        verify(client, never()).detail(anyString());
        assertThat(temp.resolve("failed-content-ids.json")).doesNotExist();
    }

    @Test
    void failedImageProbeKeepsOriginalAndRecordsHost() throws Exception {
        when(client.list("12", 1)).thenReturn(page("12", "1"));
        String food = page("39", "2", "3").replaceFirst("FD05", "FD01");
        when(client.list("39", 1)).thenReturn(food);
        when(client.detail(anyString())).thenAnswer(call -> detail(call.getArgument(0), "소개"));
        run(Mode.SAMPLE);
        verifyNoInteractions(service);
        assertThat(Files.readString(temp.resolve("manifest.json"))).contains("\"uncheckedHosts\":[\"example.com\"]");
        assertThat(Files.readString(temp.resolve("list/39/page-001.json"))).contains("http://example.com");
    }

    @Test
    void oversizedDescriptionIsIsolatedAndOnlyRetryRefetchesIt() throws Exception {
        prepare();
        String oversized = detail("1", "가".repeat(22000));
        when(client.detail("1")).thenReturn(oversized, detail("1", "복구"));
        when(client.detail("2")).thenReturn(detail("2", "다음"));
        when(client.detail("3")).thenReturn(detail("3", ""));
        run(Mode.COLLECT);
        verify(service).applyDescription("2", "다음");
        Path failed = temp.resolve("failed-content-ids.json");
        Path original = temp.resolve("detail/1.json");
        assertThat(Files.readString(failed)).isEqualTo("[\"1\"]");
        run(Mode.COLLECT);
        run(Mode.REPLAY);
        assertThat(Files.readString(original)).isEqualTo(oversized);
        assertThat(Files.readString(failed)).isEqualTo("[\"1\"]");
        verify(client).detail("1");
        run(Mode.RETRY);
        verify(client, times(2)).detail("1");
        verify(client).detail("2");
        verify(service).applyDescription("1", "복구");
        assertThat(Files.readString(failed)).isEqualTo("[]");
    }

    @Test
    void skipsUnusableSampleAndPreservesExistingDatabaseDescription() throws Exception {
        when(client.list("12", 1)).thenReturn(page("12", "1", "4"));
        when(client.list("39", 1)).thenReturn(page("39", "2", "3").replaceFirst("FD05", "FD01"));
        when(client.detail(anyString())).thenAnswer(call -> {
            String id = call.getArgument(0);
            return detail(id, id.equals("1") ? "가".repeat(22000) : "정상");
        });
        run(Mode.SAMPLE);
        verify(client).detail("4");
        when(service.applyBasicPlaces(anyList())).thenReturn(Map.of("1", 1L, "2", 2L, "3", 3L, "4", 4L));
        when(service.findDescribedIds(anyList())).thenReturn(Set.of("1"));
        run(Mode.COLLECT);
        verify(client).detail("1");
        verify(service, never()).applyDescription(org.mockito.ArgumentMatchers.eq("1"), anyString());
        verify(service).applyDescription("4", "정상");
        assertThat(Files.readString(temp.resolve("failed-content-ids.json"))).isEqualTo("[]");
    }

    @Test
    void conflictingDuplicateStopsBeforeSaving() {
        when(client.list("12", 1)).thenReturn(page("12", "1"));
        when(client.list("39", 1)).thenReturn(page("39", "1"));
        assertThatThrownBy(() -> run(Mode.COLLECT)).hasMessageContaining("충돌");
        verifyNoInteractions(service);
    }

    static PlaceSeedProperties settings(Mode mode, Path directory, String city) {
        return new PlaceSeedProperties(mode, directory, "50", city, "제주특별자치도 서귀포시",
                List.of("12", "39"), 100, Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ofSeconds(10), 2);
    }
}
