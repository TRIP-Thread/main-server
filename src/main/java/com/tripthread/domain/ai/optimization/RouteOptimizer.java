package com.tripthread.domain.ai.optimization;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

public final class RouteOptimizer {

    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double DISTANCE_EPSILON_KM = 1e-9;
    private static final int EXACT_STOP_LIMIT = 10;
    private static final int HEURISTIC_STOP_LIMIT = 64;
    private static final int NEAREST_NEIGHBOR_START_LIMIT = 8;
    private static final int TWO_OPT_PASS_LIMIT = 12;

    private RouteOptimizer() {}

    public record Stop(long placeId, double latitude, double longitude) {}

    /** Shortens one day's open route over stops with valid geographic coordinates. */
    public static List<Stop> optimize(List<Stop> stops, boolean fixedStart, boolean fixedEnd) {
        int size = stops.size();
        Thread thread = Thread.currentThread();
        if (size <= 2 || size > HEURISTIC_STOP_LIMIT || thread.isInterrupted()) {
            return stops;
        }

        List<Stop> snapshot = List.copyOf(stops);
        double[][] distances = distanceMatrix(snapshot);
        if (distances == null) {
            return stops;
        }

        int[] original = new int[size];
        for (int index = 0; index < size; index++) {
            original[index] = index;
        }
        int startCount = fixedStart ? 1 : size - (fixedEnd ? 1 : 0);
        int[] candidate;
        if (size <= EXACT_STOP_LIMIT) {
            candidate = exactRoute(distances, startCount, fixedEnd);
        } else {
            candidate = heuristicRoute(distances, original, startCount, fixedStart, fixedEnd);
        }
        if (candidate == null || thread.isInterrupted()
                || !(routeLength(candidate, distances) + DISTANCE_EPSILON_KM < routeLength(original, distances))) {
            return stops;
        }

        List<Stop> reordered = new ArrayList<>(size);
        for (int index : candidate) {
            reordered.add(snapshot.get(index));
        }
        return thread.isInterrupted() ? stops : List.copyOf(reordered);
    }

    /** Sums great-circle distances between consecutive stops in kilometers. */
    public static double distanceKm(List<Stop> stops) {
        Iterator<Stop> iterator = stops.iterator();
        if (!iterator.hasNext()) {
            return 0;
        }
        double total = 0;
        Stop previous = iterator.next();
        while (iterator.hasNext()) {
            Stop stop = iterator.next();
            total += haversine(previous, stop);
            previous = stop;
        }
        return total;
    }

    private static double[][] distanceMatrix(List<Stop> stops) {
        int size = stops.size();
        double[][] distances = new double[size][size];
        for (int first = 0; first < size; first++) {
            if (Thread.currentThread().isInterrupted()) {
                return null;
            }
            for (int second = first + 1; second < size; second++) {
                double distance = haversine(stops.get(first), stops.get(second));
                distances[first][second] = distance;
                distances[second][first] = distance;
            }
        }
        return distances;
    }

    private static double haversine(Stop from, Stop to) {
        double fromLatitude = Math.toRadians(from.latitude());
        double toLatitude = Math.toRadians(to.latitude());
        double sinLatitude = Math.sin((toLatitude - fromLatitude) / 2);
        double sinLongitude = Math.sin(Math.toRadians(to.longitude() - from.longitude()) / 2);
        double a = sinLatitude * sinLatitude
                + Math.cos(fromLatitude) * Math.cos(toLatitude) * sinLongitude * sinLongitude;
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(Math.min(1, a)));
    }

    private static int[] exactRoute(double[][] distances, int startCount, boolean fixedEnd) {
        int size = distances.length;
        int fullMask = (1 << size) - 1;
        int endBit = 1 << (size - 1);
        // best[mask][last] stores the shortest open route through mask that ends at last.
        double[][] best = new double[fullMask + 1][size];
        int[][] predecessor = new int[fullMask + 1][size];
        for (double[] row : best) {
            Arrays.fill(row, Double.POSITIVE_INFINITY);
        }
        for (int start = 0; start < startCount; start++) {
            best[1 << start][start] = 0;
        }

        for (int mask = 1; mask < fullMask; mask++) {
            if (Thread.currentThread().isInterrupted()) {
                return null;
            }
            int remaining = fullMask ^ mask;
            if (fixedEnd && remaining != endBit) {
                remaining &= ~endBit;
            }
            for (int last = 0; last < size; last++) {
                if (best[mask][last] == Double.POSITIVE_INFINITY) {
                    continue;
                }
                for (int nextBits = remaining; nextBits != 0; nextBits &= nextBits - 1) {
                    int next = Integer.numberOfTrailingZeros(nextBits);
                    int nextMask = mask | (1 << next);
                    double length = best[mask][last] + distances[last][next];
                    if (length < best[nextMask][next]) {
                        best[nextMask][next] = length;
                        predecessor[nextMask][next] = last;
                    }
                }
            }
        }

        int last = size - 1;
        if (!fixedEnd) {
            for (int index = 0; index < size - 1; index++) {
                if (best[fullMask][index] < best[fullMask][last]) {
                    last = index;
                }
            }
        }
        if (!Double.isFinite(best[fullMask][last])) {
            return null;
        }

        int[] route = new int[size];
        int mask = fullMask;
        for (int position = size - 1; position >= 0; position--) {
            route[position] = last;
            int previous = predecessor[mask][last];
            mask ^= 1 << last;
            last = previous;
        }
        return route;
    }

    private static int[] heuristicRoute(double[][] distances, int[] original, int startCount,
                                        boolean fixedStart, boolean fixedEnd) {
        int[] best = original.clone();
        improveTwoOpt(best, distances, fixedStart, fixedEnd);
        double bestLength = routeLength(best, distances);

        int startLimit = Math.min(startCount, NEAREST_NEIGHBOR_START_LIMIT);
        for (int attempt = 0; attempt < startLimit; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                return null;
            }
            int start = attempt * startCount / startLimit;
            int[] route = nearestNeighbor(distances, start, fixedEnd);
            improveTwoOpt(route, distances, fixedStart, fixedEnd);
            double length = routeLength(route, distances);
            if (length + DISTANCE_EPSILON_KM < bestLength) {
                best = route;
                bestLength = length;
            }
        }
        return best;
    }

    private static int[] nearestNeighbor(double[][] distances, int start, boolean fixedEnd) {
        int size = distances.length;
        int[] route = new int[size];
        boolean[] visited = new boolean[size];
        int endExclusive = fixedEnd ? size - 1 : size;
        route[0] = start;
        visited[start] = true;
        for (int position = 1; position < endExclusive; position++) {
            double[] from = distances[route[position - 1]];
            int nearest = -1;
            for (int next = 0; next < endExclusive; next++) {
                if (!visited[next] && (nearest == -1 || from[next] < from[nearest])) {
                    nearest = next;
                }
            }
            route[position] = nearest;
            visited[nearest] = true;
        }
        if (fixedEnd) {
            route[size - 1] = size - 1;
        }
        return route;
    }

    private static void improveTwoOpt(int[] route, double[][] distances, boolean fixedStart, boolean fixedEnd) {
        int firstMovable = fixedStart ? 1 : 0;
        int lastMovable = route.length - (fixedEnd ? 2 : 1);
        for (int pass = 0; pass < TWO_OPT_PASS_LIMIT && !Thread.currentThread().isInterrupted(); pass++) {
            double bestSaving = DISTANCE_EPSILON_KM;
            int bestFirst = -1;
            int bestLast = -1;
            for (int first = firstMovable; first < lastMovable; first++) {
                for (int last = first + 1; last <= lastMovable; last++) {
                    // Reversal preserves the internal edges. Only its boundaries can change.
                    double saving = 0;
                    if (first > 0) {
                        double[] from = distances[route[first - 1]];
                        saving += from[route[first]] - from[route[last]];
                    }
                    if (last < route.length - 1) {
                        double[] to = distances[route[last + 1]];
                        saving += to[route[last]] - to[route[first]];
                    }
                    if (saving > bestSaving) {
                        bestSaving = saving;
                        bestFirst = first;
                        bestLast = last;
                    }
                }
            }
            if (bestFirst == -1) {
                return;
            }
            for (int left = bestFirst, right = bestLast; left < right; left++, right--) {
                int swap = route[left];
                route[left] = route[right];
                route[right] = swap;
            }
        }
    }

    private static double routeLength(int[] route, double[][] distances) {
        double total = 0;
        for (int index = 1; index < route.length; index++) {
            total += distances[route[index - 1]][route[index]];
        }
        return total;
    }
}
