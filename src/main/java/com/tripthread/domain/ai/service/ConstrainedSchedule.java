package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.optimization.RouteOptimizer;
import com.tripthread.domain.ai.service.ItineraryConstraints.Rule;
import com.tripthread.domain.ai.service.TripWeatherProvider.DailyWeather;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 사용자의 복합 조건(장소 포함/제외, 순서, 일별 방문 수, 분류, 휴식일, 날씨·실내외 선호)을
 * 모두 만족하면서 하루별 이동 거리(Haversine km)와 날씨 적합도까지 함께 최적화하는 후보 일정을 탐색한다.
 */
final class ConstrainedSchedule {

    private static final int MAX_PLACES = 12;
    private static final int MAX_DAYS = 5;
    private static final int MAX_NODES = 100_000;
    private static final int EXACT_DAY_ORDER_LIMIT = 9;
    private static final double EPSILON = 1e-9;
    // Bucket zero counts all visits. The other buckets count visits by category.
    private static final List<String> CATEGORIES = List.of("ATTRACTION", "CAFE", "RESTAURANT");

    private ConstrainedSchedule() {}

    record Slot(long placeId, int dayNumber, int visitOrder) {}

    static List<Slot> propose(List<Rule> rules, PlanResponse plan) {
        return propose(rules, plan, Map.of(), List.of());
    }

    static List<Slot> propose(
            List<Rule> rules,
            PlanResponse plan,
            Map<Long, String> environments,
            List<DailyWeather> dailyWeather) {
        boolean hasWeatherSignal = dailyWeather != null && dailyWeather.stream().anyMatch(DailyWeather::rainyOrSnowy);
        if ((rules.isEmpty() && !hasWeatherSignal) || plan.totalDays() < 1 || plan.totalDays() > MAX_DAYS
                || Thread.currentThread().isInterrupted()) {
            return List.of();
        }
        var places = GenerationRun.places(plan).limit(MAX_PLACES + 1).toList();
        if (places.isEmpty() || places.size() > MAX_PLACES) {
            return List.of();
        }
        return new Search(places, (int) plan.totalDays(), environments, dailyWeather).propose(rules);
    }

    private static final class Search {
        private final List<PlanPlace> places;
        private final Map<Long, Integer> placeBits = new HashMap<>();
        private final double[][] distances;
        private final int indoorMask;
        private final int outdoorMask;
        private final DayLimits[] days;
        private final int[] categoryMasks;
        private final int[] predecessors;
        private final int[] prerequisites;
        private final int[] possibleFromDay;
        private final int[] capacityFromDay;
        private final double[][] bestSeenCost;
        private final int[] selected;
        private int required;
        private int[] best;
        private int bestSize;
        private double bestCost = Double.POSITIVE_INFINITY;
        private int nodes;
        private boolean stopped;

        private Search(
                List<PlanPlace> places,
                int dayCount,
                Map<Long, String> environments,
                List<DailyWeather> dailyWeather) {
            this.places = places;
            int subsetCount = 1 << places.size();
            int allPlaces = subsetCount - 1;
            distances = distanceMatrix(places);
            categoryMasks = new int[CATEGORIES.size() + 1];
            categoryMasks[0] = allPlaces;
            int indoor = 0;
            int outdoor = 0;
            for (int i = 0; i < places.size(); i++) {
                var place = places.get(i);
                int bit = 1 << i;
                placeBits.put(place.placeId(), bit);
                for (int category = 0; category < CATEGORIES.size(); category++) {
                    if (CATEGORIES.get(category).equals(place.category())) {
                        categoryMasks[category + 1] |= bit;
                    }
                }
                String env = environments != null && environments.containsKey(place.placeId())
                        ? environments.get(place.placeId())
                        : PlaceContextEnricher.classifyEnvironment(place, null);
                if (PlaceContextEnricher.isIndoorFriendly(env)) {
                    indoor |= bit;
                }
                if (PlaceContextEnricher.isOutdoorFriendly(env)) {
                    outdoor |= bit;
                }
            }
            this.indoorMask = indoor;
            this.outdoorMask = outdoor;
            days = new DayLimits[dayCount];
            for (int day = 0; day < dayCount; day++) {
                days[day] = new DayLimits(allPlaces);
            }
            if (dailyWeather != null) {
                boolean hasRainyDay = dailyWeather.stream().anyMatch(DailyWeather::rainyOrSnowy);
                for (DailyWeather weather : dailyWeather) {
                    int idx = weather.dayNumber() - 1;
                    if (idx < 0 || idx >= dayCount) {
                        continue;
                    }
                    if (weather.rainyOrSnowy()) {
                        days[idx].softPreferIndoor = true;
                    } else if (hasRainyDay && weather.clear()) {
                        days[idx].softPreferOutdoor = true;
                    }
                }
            }
            predecessors = new int[places.size()];
            prerequisites = new int[subsetCount];
            possibleFromDay = new int[dayCount + 1];
            capacityFromDay = new int[dayCount + 1];
            bestSeenCost = new double[dayCount][subsetCount];
            for (double[] row : bestSeenCost) {
                Arrays.fill(row, Double.POSITIVE_INFINITY);
            }
            selected = new int[dayCount];
        }

        private List<Slot> propose(List<Rule> rules) {
            for (Rule rule : rules) {
                apply(rule);
            }
            for (int subset = 1; subset < prerequisites.length; subset++) {
                int bit = Integer.lowestOneBit(subset);
                prerequisites[subset] = prerequisites[subset ^ bit] | predecessors[Integer.numberOfTrailingZeros(bit)];
            }
            int activeDays = 0;
            for (int day = days.length - 1; day >= 0; day--) {
                var limits = days[day];
                int possible = 0;
                int capacity = 0;
                for (int subset = limits.allowed; ; subset = (subset - 1) & limits.allowed) {
                    if (!takeNode()) {
                        return List.of();
                    }
                    if (fits(subset, limits)) {
                        DayOrder order = computeBestOrder(subset, limits);
                        if (order != null) {
                            limits.orderBySubset.put(subset, order);
                            limits.options.add(subset);
                            possible |= subset;
                            capacity = Math.max(capacity, Integer.bitCount(subset));
                        }
                    }
                    if (subset == 0) {
                        break;
                    }
                }
                if (limits.options.isEmpty()) {
                    return List.of();
                }
                possibleFromDay[day] = possible | possibleFromDay[day + 1];
                capacityFromDay[day] = capacity + capacityFromDay[day + 1];
                if (capacity > 0) {
                    activeDays++;
                }
            }
            int upperBound = Math.min(Integer.bitCount(possibleFromDay[0]), capacityFromDay[0]);
            if (upperBound == 0) {
                return List.of();
            }
            int extraVisits = upperBound % activeDays;
            for (var day : days) {
                if (day.options.stream().noneMatch(subset -> subset != 0)) {
                    day.preferredSize = 0;
                    continue;
                }
                day.preferredSize = upperBound / activeDays + (extraVisits > 0 ? 1 : 0);
                extraVisits--;
                day.options.sort(Comparator.comparingDouble(subset -> daySubsetCost(day, subset)));
            }
            find(0, 0, 0.0, upperBound);
            return Thread.currentThread().isInterrupted() || best == null ? List.of() : slots();
        }

        private void apply(Rule rule) {
            int day = rule.day() == null ? -1 : rule.day() - 1;
            int place = rule.placeId() == null ? 0 : placeBits.get(rule.placeId());
            switch (rule.type()) {
                case "INCLUDE" -> require(place, day);
                case "EXCLUDE" -> {
                    for (int i = 0; i < days.length; i++) {
                        if (day < 0 || i == day) {
                            days[i].allowed &= ~place;
                        }
                    }
                }
                case "FIRST" -> {
                    require(place, day);
                    days[day].first |= place;
                }
                case "LAST" -> {
                    require(place, day);
                    days[day].last |= place;
                }
                case "BEFORE" -> {
                    int other = placeBits.get(rule.otherPlaceId());
                    require(place | other, day);
                    predecessors[Integer.numberOfTrailingZeros(other)] |= place;
                }
                case "MIN_VISITS", "MIN_CATEGORY", "MAX_VISITS", "MAX_CATEGORY" -> {
                    int bucket = rule.category() == null ? 0 : CATEGORIES.indexOf(rule.category()) + 1;
                    for (int i = 0; i < days.length; i++) {
                        if (day < 0 || i == day) {
                            days[i].limit(bucket, rule.count(), rule.type().startsWith("MIN"));
                        }
                    }
                }
                case "FREE_DAY" -> days[day].allowed = 0;
                case "PREFER_INDOOR" -> {
                    for (int i = 0; i < days.length; i++) {
                        if (day < 0 || i == day) {
                            days[i].preferIndoor = true;
                            if (day >= 0) {
                                days[i].requireNonEmptyForEnv = true;
                            }
                        }
                    }
                }
                case "PREFER_OUTDOOR" -> {
                    for (int i = 0; i < days.length; i++) {
                        if (day < 0 || i == day) {
                            days[i].preferOutdoor = true;
                            if (day >= 0) {
                                days[i].requireNonEmptyForEnv = true;
                            }
                        }
                    }
                }
                default -> throw new IllegalArgumentException("Unexpected itinerary rule type: " + rule.type());
            }
        }

        private void require(int places, int day) {
            required |= places;
            if (day >= 0) {
                days[day].required |= places;
                for (int i = 0; i < days.length; i++) {
                    if (i != day) {
                        days[i].allowed &= ~places;
                    }
                }
            }
        }

        private boolean fits(int subset, DayLimits limits) {
            if ((subset & limits.required) != limits.required
                    || Integer.bitCount(limits.first) > 1 || Integer.bitCount(limits.last) > 1) {
                return false;
            }
            for (int bucket = 0; bucket < categoryMasks.length; bucket++) {
                int count = Integer.bitCount(subset & categoryMasks[bucket]);
                if (count < limits.minimum[bucket] || count > limits.maximum[bucket]) {
                    return false;
                }
            }
            if (limits.preferIndoor) {
                if (subset == 0 && limits.requireNonEmptyForEnv) {
                    return false;
                }
                if (subset != 0) {
                    int indoor = Integer.bitCount(subset & indoorMask);
                    int outdoor = Integer.bitCount(subset & ~indoorMask);
                    if (indoor <= outdoor) {
                        return false;
                    }
                }
            }
            if (limits.preferOutdoor) {
                if (subset == 0 && limits.requireNonEmptyForEnv) {
                    return false;
                }
                if (subset != 0) {
                    int outdoor = Integer.bitCount(subset & outdoorMask);
                    int indoor = Integer.bitCount(subset & ~outdoorMask);
                    if (outdoor <= indoor) {
                        return false;
                    }
                }
            }
            return true;
        }

        private DayOrder computeBestOrder(int subset, DayLimits limits) {
            int size = Integer.bitCount(subset);
            if (size == 0) {
                return new DayOrder(new int[0], 0.0);
            }
            int[] nodes = new int[size];
            int idx = 0;
            for (int bits = subset; bits != 0; bits &= bits - 1) {
                nodes[idx++] = Integer.numberOfTrailingZeros(bits);
            }
            if (size == 1) {
                return new DayOrder(nodes, 0.0);
            }
            if (size > EXACT_DAY_ORDER_LIMIT) {
                return greedyTopologicalOrder(subset, limits, size);
            }
            int[] localPred = new int[size];
            int firstLocal = -1;
            int lastLocal = -1;
            for (int i = 0; i < size; i++) {
                int bit = 1 << nodes[i];
                if ((limits.first & bit) != 0) {
                    firstLocal = i;
                }
                if ((limits.last & bit) != 0) {
                    lastLocal = i;
                }
                int predBits = predecessors[nodes[i]] & subset;
                for (int j = 0; j < size; j++) {
                    if ((predBits & (1 << nodes[j])) != 0) {
                        localPred[i] |= (1 << j);
                    }
                }
            }
            int fullMask = (1 << size) - 1;
            double[][] dp = new double[fullMask + 1][size];
            int[][] parent = new int[fullMask + 1][size];
            for (double[] row : dp) {
                Arrays.fill(row, Double.POSITIVE_INFINITY);
            }
            for (int start = 0; start < size; start++) {
                if (firstLocal != -1 && start != firstLocal) {
                    continue;
                }
                if (lastLocal != -1 && start == lastLocal) {
                    continue;
                }
                if (localPred[start] != 0) {
                    continue;
                }
                dp[1 << start][start] = 0.0;
                parent[1 << start][start] = -1;
            }
            for (int mask = 1; mask < fullMask; mask++) {
                int remaining = fullMask ^ mask;
                boolean choosingLast = Integer.bitCount(remaining) == 1;
                for (int last = 0; last < size; last++) {
                    double cur = dp[mask][last];
                    if (cur == Double.POSITIVE_INFINITY) {
                        continue;
                    }
                    for (int nextBits = remaining; nextBits != 0; nextBits &= nextBits - 1) {
                        int next = Integer.numberOfTrailingZeros(nextBits);
                        if (lastLocal != -1 && next == lastLocal && !choosingLast) {
                            continue;
                        }
                        if ((localPred[next] & mask) != localPred[next]) {
                            continue;
                        }
                        int nextMask = mask | (1 << next);
                        double nextDist = cur + distances[nodes[last]][nodes[next]];
                        if (nextDist + EPSILON < dp[nextMask][next]) {
                            dp[nextMask][next] = nextDist;
                            parent[nextMask][next] = last;
                        }
                    }
                }
            }
            int bestLast = -1;
            double bestDist = Double.POSITIVE_INFINITY;
            for (int end = 0; end < size; end++) {
                if (lastLocal != -1 && end != lastLocal) {
                    continue;
                }
                if (dp[fullMask][end] < bestDist) {
                    bestDist = dp[fullMask][end];
                    bestLast = end;
                }
            }
            if (bestLast == -1) {
                return null;
            }
            int[] order = new int[size];
            int mask = fullMask;
            int cur = bestLast;
            for (int pos = size - 1; pos >= 0; pos--) {
                order[pos] = nodes[cur];
                int prev = parent[mask][cur];
                mask ^= (1 << cur);
                cur = prev;
            }
            return new DayOrder(order, bestDist);
        }

        private DayOrder greedyTopologicalOrder(int subset, DayLimits limits, int size) {
            int[] order = new int[size];
            int pos = 0;
            double dist = 0.0;
            int prevIdx = -1;
            for (int remaining = subset; remaining != 0; ) {
                int nextBit = nextVisitNearest(remaining, limits, prevIdx);
                if (nextBit == 0) {
                    return null;
                }
                int nextIdx = Integer.numberOfTrailingZeros(nextBit);
                if (prevIdx >= 0) {
                    dist += distances[prevIdx][nextIdx];
                }
                order[pos++] = nextIdx;
                prevIdx = nextIdx;
                remaining ^= nextBit;
            }
            return new DayOrder(order, dist);
        }

        private int nextVisitNearest(int remaining, DayLimits limits, int prevIdx) {
            int candidates = remaining;
            if ((remaining & limits.first) != 0) {
                candidates &= limits.first;
            }
            if ((remaining & ~limits.last) != 0) {
                candidates &= ~limits.last;
            }
            int chosen = 0;
            double bestDist = Double.POSITIVE_INFINITY;
            while (candidates != 0) {
                int bit = Integer.lowestOneBit(candidates);
                int idx = Integer.numberOfTrailingZeros(bit);
                if ((predecessors[idx] & remaining) == 0) {
                    double d = prevIdx < 0 ? 0.0 : distances[prevIdx][idx];
                    if (chosen == 0 || d < bestDist) {
                        chosen = bit;
                        bestDist = d;
                    }
                }
                candidates ^= bit;
            }
            return chosen;
        }

        private double daySubsetCost(DayLimits limits, int subset) {
            DayOrder order = limits.orderBySubset.get(subset);
            double distanceKm = order == null ? 0.0 : order.distanceKm();
            double weatherPenalty = 0.0;
            if (subset != 0) {
                if (limits.preferIndoor || (limits.softPreferIndoor && !limits.preferOutdoor)) {
                    int nonIndoor = Integer.bitCount(subset & ~indoorMask);
                    weatherPenalty += nonIndoor * (limits.preferIndoor ? 40.0 : 25.0);
                } else if (limits.preferOutdoor || limits.softPreferOutdoor) {
                    int nonOutdoor = Integer.bitCount(subset & ~outdoorMask);
                    weatherPenalty += nonOutdoor * (limits.preferOutdoor ? 40.0 : 2.0);
                }
            }
            int diff = Math.abs(Integer.bitCount(subset) - limits.preferredSize);
            double balancePenalty = diff * diff * 6.0;
            return weatherPenalty + distanceKm + balancePenalty;
        }

        private boolean find(int day, int used, double currentCost, int upperBound) {
            int size = Integer.bitCount(used);
            int reachable = used | possibleFromDay[day];
            int maxPossible = Math.min(Integer.bitCount(reachable), size + capacityFromDay[day]);
            if ((required & ~reachable) != 0 || maxPossible < bestSize) {
                return false;
            }
            if (maxPossible == bestSize && currentCost >= bestCost - EPSILON) {
                return false;
            }
            if (day == days.length) {
                if (size > bestSize || (size == bestSize && currentCost + EPSILON < bestCost)) {
                    best = selected.clone();
                    bestSize = size;
                    bestCost = currentCost;
                }
                return bestSize == upperBound && bestCost <= EPSILON;
            }
            if (currentCost >= bestSeenCost[day][used] - EPSILON) {
                return false;
            }
            bestSeenCost[day][used] = currentCost;
            for (int subset : days[day].options) {
                if (!takeNode()) {
                    return true;
                }
                int combined = used | subset;
                if ((used & subset) == 0 && (prerequisites[subset] & ~combined) == 0) {
                    selected[day] = subset;
                    if (find(day + 1, combined, currentCost + daySubsetCost(days[day], subset), upperBound)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean takeNode() {
            stopped = ++nodes > MAX_NODES || Thread.currentThread().isInterrupted();
            return !stopped;
        }

        private List<Slot> slots() {
            var slots = new ArrayList<Slot>(bestSize);
            for (int day = 0; day < days.length; day++) {
                DayOrder order = days[day].orderBySubset.get(best[day]);
                if (order == null) {
                    continue;
                }
                int visitOrder = 1;
                for (int placeIndex : order.placeIndices()) {
                    slots.add(new Slot(places.get(placeIndex).placeId(), day + 1, visitOrder++));
                }
            }
            return List.copyOf(slots);
        }

        private static double[][] distanceMatrix(List<PlanPlace> places) {
            int n = places.size();
            double[][] matrix = new double[n][n];
            for (int i = 0; i < n; i++) {
                if (!PlaceContextEnricher.hasUsableCoordinate(places.get(i))) {
                    continue;
                }
                var from = PlaceContextEnricher.toStop(places.get(i));
                for (int j = i + 1; j < n; j++) {
                    if (!PlaceContextEnricher.hasUsableCoordinate(places.get(j))) {
                        continue;
                    }
                    double km = RouteOptimizer.distanceKm(List.of(from, PlaceContextEnricher.toStop(places.get(j))));
                    matrix[i][j] = km;
                    matrix[j][i] = km;
                }
            }
            return matrix;
        }
    }

    private record DayOrder(int[] placeIndices, double distanceKm) {}

    private static final class DayLimits {
        private final int[] minimum = new int[CATEGORIES.size() + 1];
        private final int[] maximum = new int[CATEGORIES.size() + 1];
        private final List<Integer> options = new ArrayList<>();
        private final Map<Integer, DayOrder> orderBySubset = new HashMap<>();
        private int allowed;
        private int required;
        private int first;
        private int last;
        private int preferredSize;
        private boolean preferIndoor;
        private boolean preferOutdoor;
        private boolean requireNonEmptyForEnv;
        private boolean softPreferIndoor;
        private boolean softPreferOutdoor;

        private DayLimits(int allowed) {
            this.allowed = allowed;
            Arrays.fill(maximum, MAX_PLACES);
        }

        private void limit(int bucket, int count, boolean lowerBound) {
            if (lowerBound) {
                minimum[bucket] = Math.max(minimum[bucket], count);
            } else {
                maximum[bucket] = Math.min(maximum[bucket], count);
            }
        }
    }
}
