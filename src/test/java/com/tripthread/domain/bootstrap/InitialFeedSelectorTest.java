package com.tripthread.domain.bootstrap;

import static com.tripthread.domain.place.enums.PlaceCategory.ATTRACTION;
import static com.tripthread.domain.place.enums.PlaceCategory.CAFE;
import static com.tripthread.domain.place.enums.PlaceCategory.RESTAURANT;
import static org.assertj.core.api.Assertions.assertThat;

import com.tripthread.domain.bootstrap.InitialFeedSelector.Selection;
import com.tripthread.domain.feed.domain.InitialFeedPlan.Image;
import com.tripthread.domain.feed.domain.InitialFeedPlan.Slot;
import com.tripthread.domain.place.dto.SeedPlace;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class InitialFeedSelectorTest {
    private final InitialFeedSelector selector = new InitialFeedSelector();

    private SeedPlace place(int id, PlaceCategory category, double latitude, String image) {
        return new SeedPlace(id, "장소" + id, category, "주소", "소개", latitude, 126.5, image);
    }

    @Test
    void balancedStablePlanResumesAndStopsAtTwenty() {
        var places = IntStream.range(0, 60)
                .mapToObj(i -> place(i, PlaceCategory.values()[i % 3], 33.2, "url" + i)).toList();
        var plan = selector.select(places, List.of(), false);
        assertThat(plan).hasSize(20).isEqualTo(selector.select(places.reversed(), List.of(), false));
        for (Slot slot : Slot.values()) {
            assertThat(plan).filteredOn(p -> p.slot() == slot).hasSize(slot.quota);
        }
        assertThat(plan.stream().flatMap(s -> s.places().stream()).map(SeedPlace::id).toList())
                .hasSize(27).doesNotHaveDuplicates();
        assertThat(selector.select(places, List.of(), true)).extracting(Selection::slot)
                .containsExactly(Slot.COURSE, Slot.SIGHT, Slot.CAFE_ONLY, Slot.FOOD);

        List<Image> existing = new ArrayList<>();
        for (int i = 0; i < plan.size(); i++) {
            for (var p : plan.get(i).places()) {
                existing.add(new Image(i, p.id(), p.thumbnailUrl()));
            }
            if (i == 16) {
                assertThat(selector.select(places, existing, false)).hasSize(3);
            }
        }
        Collections.reverse(existing);
        assertThat(selector.select(places, existing, false)).isEmpty();
    }

    @Test
    void enforcesDistanceAndUniqueImagesEvenWithFewCandidates() {
        var places = List.of(place(1, ATTRACTION, 33.2, "url1"), place(2, CAFE, 33.2, "url1"),
                place(3, RESTAURANT, 33.4, "url3"), place(4, CAFE, 33.2, ""));
        assertThat(selector.select(places, List.of(), false)).extracting(Selection::slot)
                .containsExactly(Slot.SIGHT, Slot.FOOD);
    }
}
