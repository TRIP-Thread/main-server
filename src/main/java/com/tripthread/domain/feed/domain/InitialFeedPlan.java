package com.tripthread.domain.feed.domain;

import static com.tripthread.domain.place.enums.PlaceCategory.ATTRACTION;
import static com.tripthread.domain.place.enums.PlaceCategory.CAFE;
import static com.tripthread.domain.place.enums.PlaceCategory.RESTAURANT;

import com.tripthread.domain.place.dto.SeedPlace;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public final class InitialFeedPlan {

    public record Image(long postId, long placeId, String imageUrl) {}

    public enum Slot {
        COURSE(2, ATTRACTION, RESTAURANT, CAFE),
        TEA(2, ATTRACTION, CAFE),
        MEAL(1, ATTRACTION, RESTAURANT),
        SIGHT(5, ATTRACTION),
        CAFE_ONLY(5, CAFE),
        FOOD(5, RESTAURANT);

        public final int quota;
        public final List<PlaceCategory> categories;

        Slot(int quota, PlaceCategory... categories) {
            this.quota = quota;
            this.categories = List.of(categories);
        }
    }

    private final Set<Long> ids = new HashSet<>();
    private final Set<String> urls = new HashSet<>();
    private final List<List<PlaceCategory>> existing;

    public InitialFeedPlan(List<SeedPlace> places, List<Image> images) {
        var byId = places.stream().collect(Collectors.toMap(SeedPlace::id, p -> p));
        var posts = images.stream().collect(Collectors.groupingBy(Image::postId));
        existing = posts.values().stream()
                .filter(rows -> rows.stream().allMatch(i -> byId.containsKey(i.placeId())))
                .map(rows -> {
                    rows.forEach(i -> {
                        ids.add(i.placeId());
                        urls.add(i.imageUrl());
                    });
                    return rows.stream().map(i -> byId.get(i.placeId()).category()).toList();
                }).toList();
    }

    public int remaining(Slot slot) {
        long used = existing.stream().filter(c -> c.size() == slot.categories.size()
                && c.containsAll(slot.categories)).count();
        return Math.max(0, slot.quota - (int) used);
    }

    public int remainingTotal() {
        return Math.max(0, 20 - existing.size());
    }

    public boolean available(SeedPlace place) {
        return !ids.contains(place.id()) && !urls.contains(place.thumbnailUrl())
                && place.thumbnailUrl() != null && !place.thumbnailUrl().isBlank();
    }

    public boolean reserve(Slot slot, List<SeedPlace> selection) {
        if (remaining(slot) == 0 || remainingTotal() == 0
                || !selection.stream().map(SeedPlace::category).toList().equals(slot.categories)
                || !selection.stream().allMatch(this::available)
                || selection.stream().map(SeedPlace::thumbnailUrl).distinct().count() != selection.size()
                || selection.stream().map(SeedPlace::id).distinct().count() != selection.size()) {
            return false;
        }
        selection.forEach(p -> {
            ids.add(p.id());
            urls.add(p.thumbnailUrl());
        });
        return true;
    }
}
