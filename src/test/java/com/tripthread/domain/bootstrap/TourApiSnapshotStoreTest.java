package com.tripthread.domain.bootstrap;

import static com.tripthread.domain.bootstrap.TourApiPlaceSeederTest.settings;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.domain.bootstrap.client.TourApiResponse;
import com.tripthread.domain.bootstrap.config.PlaceSeedProperties.Mode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TourApiSnapshotStoreTest {

    @TempDir Path temp;

    @Test
    void validatesBeforeReplacingAndDetectsCorruption() throws Exception {
        var config = settings(Mode.COLLECT, temp, "130");
        try (var store = new TourApiSnapshotStore(config)) {
            assertThatThrownBy(() -> new TourApiSnapshotStore(config)).isInstanceOf(IllegalStateException.class);
            String good = """
                    {"response":{"header":{"resultCode":"0000"},"body":{"items":{"item":[{"contentid":"1"}]}}}}
                    """;
            store.saveDetail("1", good);
            assertThatThrownBy(() -> store.saveDetail("1", good.replace("1", "2")))
                    .isInstanceOf(TourApiResponse.Invalid.class);
            assertThat(store.overview("1")).contains("");
            assertThatThrownBy(() -> store.overview("../1")).isInstanceOf(IllegalArgumentException.class);
            Files.writeString(temp.resolve("detail/1.json"), "{");
            assertThat(store.overview("1")).isEmpty();
            store.saveFailures(Set.of("1"));
        }
        try (var store = new TourApiSnapshotStore(settings(Mode.REPLAY, temp, "130"))) {
            assertThat(store.failures()).containsExactly("1");
            assertThatThrownBy(() -> store.saveFailures(Set.of())).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void rejectsIncompleteOrChangedPageAndDifferentConditions() throws Exception {
        try (var store = new TourApiSnapshotStore(settings(Mode.COLLECT, temp, "130"))) {
            String good = """
                    {"response":{"header":{"resultCode":"0000"},"body":{"items":{"item":[{}]},
                    "totalCount":1,"numOfRows":100,"pageNo":1}}}
                    """;
            store.savePage("12", 1, good);
            String last = good.replace("Count\":1", "Count\":250").replace("pageNo\":1", "pageNo\":3")
                    .replace("Rows\":100", "Rows\":50").replace("[{}]", "[" + "{},".repeat(49) + "{}]");
            assertThat(TourApiResponse.page(last, 3, 100).items().size()).isEqualTo(50);
            assertThatThrownBy(() -> TourApiResponse.page(last.replace("Rows\":50", "Rows\":49"), 3, 100))
                    .isInstanceOf(TourApiResponse.Invalid.class);
            assertThatThrownBy(() -> store.savePage("12", 1, good.replace("[{}]", "[]")))
                    .isInstanceOf(TourApiResponse.Invalid.class);
            assertThatThrownBy(() -> store.savePage("12", 1, good.replace("[{}]", "[{},{}]")
                    .replace("Count\":1", "Count\":2"))).hasMessageContaining("총건수");
            assertThat(store.page("12", 1)).isPresent();
        }
        assertThatThrownBy(() -> new TourApiSnapshotStore(settings(Mode.COLLECT, temp, "131")))
                .hasMessageContaining("조건");
    }
}
