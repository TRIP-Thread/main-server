package com.tripthread.domain.bootstrap;

import com.tripthread.domain.feed.domain.InitialFeedPlan;
import com.tripthread.domain.feed.domain.InitialFeedPlan.Image;
import com.tripthread.domain.feed.domain.InitialFeedPlan.Slot;
import com.tripthread.domain.place.dto.SeedPlace;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import lombok.extern.slf4j.Slf4j;

@Slf4j
final class InitialFeedSelector {
    record Selection(Slot slot, List<SeedPlace> places) {}

    private static final double MAX_KM = 5;

    List<Selection> select(List<SeedPlace> places, List<Image> existing, boolean sample) {
        var plan = new InitialFeedPlan(places, existing);
        var sorted = places.stream()
                .sorted(Comparator.comparing((SeedPlace p) -> p.description() == null || p.description().isBlank())
                        .thenComparingLong(SeedPlace::id)).toList();
        List<Selection> result = new ArrayList<>();
        boolean hasCourse = false;
        for (Slot slot : Slot.values()) {
            boolean multi = slot.categories.size() > 1;
            if (sample && multi && hasCourse) {
                continue;
            }
            int count = Math.min(plan.remaining(slot), sample ? 1 : slot.quota);
            for (int i = 0; i < count && result.size() < plan.remainingTotal(); i++) {
                List<SeedPlace> group = new ArrayList<>();
                if (!choose(sorted, slot, plan, group)) {
                    log.warn("피드 후보 부족 slot={} missing={}", slot, count - i);
                    break;
                }
                result.add(new Selection(slot, List.copyOf(group)));
                hasCourse |= multi;
            }
        }
        return result;
    }

    // 3곳 코스부터 배정하고, 조합이 완성되지 않으면 다음 후보를 확인한다.
    private boolean choose(List<SeedPlace> places, Slot slot, InitialFeedPlan plan, List<SeedPlace> group) {
        if (group.size() == slot.categories.size()) {
            return plan.reserve(slot, group);
        }
        for (SeedPlace p : places) {
            if (p.category() != slot.categories.get(group.size()) || !plan.available(p)
                    || group.stream().anyMatch(q -> q.thumbnailUrl().equals(p.thumbnailUrl()) || km(q, p) > MAX_KM)) {
                continue;
            }
            group.add(p);
            if (choose(places, slot, plan, group)) {
                return true;
            }
            group.removeLast();
        }
        return false;
    }

    private double km(SeedPlace a, SeedPlace b) {
        double lat = Math.toRadians(a.latitude() - b.latitude());
        double lon = Math.toRadians(a.longitude() - b.longitude());
        double h = Math.pow(Math.sin(lat / 2), 2) + Math.cos(Math.toRadians(a.latitude()))
                * Math.cos(Math.toRadians(b.latitude())) * Math.pow(Math.sin(lon / 2), 2);
        return 12742 * Math.asin(Math.sqrt(h));
    }
}
