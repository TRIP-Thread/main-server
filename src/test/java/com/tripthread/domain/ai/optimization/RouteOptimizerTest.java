package com.tripthread.domain.ai.optimization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tripthread.domain.ai.optimization.RouteOptimizer.Stop;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class RouteOptimizerTest {

    private static final double DISTANCE_TOLERANCE_KM = 1e-8;
    private static final double ONE_DEGREE_KM = Math.PI * 6371 / 180;

    @Test
    void measuresOnlyConsecutiveGreatCircleLegs() {
        assertEquals(0, RouteOptimizer.distanceKm(List.of()));
        assertEquals(0, RouteOptimizer.distanceKm(equatorialStops(0)));
        assertEquals(180 * ONE_DEGREE_KM, RouteOptimizer.distanceKm(equatorialStops(0, 90, 180)),
                DISTANCE_TOLERANCE_KM);
        assertEquals(180 * ONE_DEGREE_KM, RouteOptimizer.distanceKm(equatorialStops(0, 180)),
                DISTANCE_TOLERANCE_KM);
        assertEquals(2 * ONE_DEGREE_KM, RouteOptimizer.distanceKm(equatorialStops(179, -179)),
                DISTANCE_TOLERANCE_KM);
    }

    @Test
    void exactRouteMatchesAllPermutationsWithEachEndpointConstraint() {
        Random random = new Random(20261224);
        List<Stop> original = new ArrayList<>();
        for (int size = 1; size <= 8; size++) {
            original.add(new Stop(size, random.nextDouble(-80, 80), random.nextDouble(-180, 180)));
            if (size < 3) {
                continue;
            }
            for (boolean fixedStart : new boolean[]{false, true}) {
                for (boolean fixedEnd : new boolean[]{false, true}) {
                    assertExact(original, fixedStart, fixedEnd);
                }
            }
        }
    }

    @Test
    void usesTheExactRouteForTenStops() {
        List<Stop> stops = List.of(new Stop(1, 32, 126), new Stop(2, 34.8, 126.1),
                new Stop(3, 33.3, 126.8), new Stop(4, 32.1, 127), new Stop(5, 33.3, 126.4),
                new Stop(6, 33.4, 126.1), new Stop(7, 33.7, 126.9), new Stop(8, 35.2, 126.5),
                new Stop(9, 32.7, 126.1), new Stop(10, 33.3, 126.6));
        assertExact(stops, true, true);
    }

    @Test
    void twoOptImprovesAFixedEndpointNearestNeighborRoute() {
        List<Stop> nearestNeighbor = equatorialStops(4, 5, 6, 7, 9, 10, 11, 12, 2, 1, 0, 8);
        List<Stop> optimized = RouteOptimizer.optimize(nearestNeighbor, true, true);

        assertRouteConstraints(nearestNeighbor, optimized, true, true);
        assertEquals(28 * ONE_DEGREE_KM, RouteOptimizer.distanceKm(nearestNeighbor), DISTANCE_TOLERANCE_KM);
        assertEquals(20 * ONE_DEGREE_KM, RouteOptimizer.distanceKm(optimized), DISTANCE_TOLERANCE_KM);
    }

    @Test
    void heuristicImprovesTheRouteForEachEndpointConstraintWithoutEditingTheInput() {
        List<Stop> original = equatorialStops(0, 10, 1, 9, 2, 8, 3, 7, 4, 6, 5);
        List<Stop> mutable = new ArrayList<>(original);
        for (boolean fixedStart : new boolean[]{false, true}) {
            for (boolean fixedEnd : new boolean[]{false, true}) {
                List<Stop> optimized = RouteOptimizer.optimize(mutable, fixedStart, fixedEnd);
                assertRouteConstraints(original, optimized, fixedStart, fixedEnd);
                assertTrue(RouteOptimizer.distanceKm(optimized) < RouteOptimizer.distanceKm(original));
                assertEquals(optimized, RouteOptimizer.optimize(mutable, fixedStart, fixedEnd));
                assertEquals(original, mutable);
            }
        }
    }

    @Test
    void keepsInputForTrivialRoutesAndTies() {
        for (List<Stop> stops : List.of(equatorialStops(), equatorialStops(0), equatorialStops(10, 0),
                equatorialStops(3, 2, 1, 0), equatorialStops(0, 0, 0, 0),
                equatorialStops(10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0))) {
            assertSame(stops, RouteOptimizer.optimize(stops, false, false));
        }
    }

    @Test
    void keepsEachStopWhenCoordinatesCoincide() {
        List<Stop> original = equatorialStops(0, 2, 1, 1, 3);
        List<Stop> optimized = RouteOptimizer.optimize(original, true, true);

        assertRouteConstraints(original, optimized, true, true);
        assertEquals(3 * ONE_DEGREE_KM, RouteOptimizer.distanceKm(optimized), DISTANCE_TOLERANCE_KM);
    }

    @Test
    void skipsOversizedInputWithoutReadingAnyStops() {
        List<Stop> oversized = new AbstractList<>() {
            @Override
            public Stop get(int index) {
                throw new AssertionError("oversized route was read");
            }

            @Override
            public int size() {
                return Integer.MAX_VALUE;
            }
        };
        assertSame(oversized, RouteOptimizer.optimize(oversized, false, false));
    }

    @Test
    void preservesInterruptStatusAndInput() {
        List<Stop> original = equatorialStops(0, 3, 1, 2, 4);
        Thread.currentThread().interrupt();
        try {
            assertSame(original, RouteOptimizer.optimize(original, true, true));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void keepsInputWhenInterruptedDuringOptimization() {
        List<Stop> stops = equatorialStops(0, 3, 1, 2, 4);
        List<Stop> interrupting = new AbstractList<>() {
            @Override
            public Stop get(int index) {
                Thread.currentThread().interrupt();
                return stops.get(index);
            }

            @Override
            public int size() {
                return stops.size();
            }
        };
        try {
            assertSame(interrupting, RouteOptimizer.optimize(interrupting, true, true));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    private static List<Stop> equatorialStops(double... longitudes) {
        List<Stop> stops = new ArrayList<>();
        for (int index = 0; index < longitudes.length; index++) {
            stops.add(new Stop(index + 1, 0, longitudes[index]));
        }
        return List.copyOf(stops);
    }

    private static void assertExact(List<Stop> original, boolean fixedStart, boolean fixedEnd) {
        List<Stop> optimized = RouteOptimizer.optimize(original, fixedStart, fixedEnd);
        int firstMovable = fixedStart ? 1 : 0;
        int endExclusive = original.size() - (fixedEnd ? 1 : 0);
        double shortest = shortestPermutation(new ArrayList<>(original), firstMovable, endExclusive);

        assertRouteConstraints(original, optimized, fixedStart, fixedEnd);
        assertEquals(shortest, RouteOptimizer.distanceKm(optimized), DISTANCE_TOLERANCE_KM);
    }

    private static double shortestPermutation(List<Stop> route, int position, int endExclusive) {
        if (position == endExclusive) {
            return RouteOptimizer.distanceKm(route);
        }
        double shortest = Double.POSITIVE_INFINITY;
        for (int next = position; next < endExclusive; next++) {
            Collections.swap(route, position, next);
            shortest = Math.min(shortest, shortestPermutation(route, position + 1, endExclusive));
            Collections.swap(route, position, next);
        }
        return shortest;
    }

    private static void assertRouteConstraints(List<Stop> original, List<Stop> optimized,
                                               boolean fixedStart, boolean fixedEnd) {
        assertEquals(original.size(), optimized.size());
        assertEquals(new HashSet<>(original), new HashSet<>(optimized));
        if (fixedStart) {
            assertSame(original.getFirst(), optimized.getFirst());
        }
        if (fixedEnd) {
            assertSame(original.getLast(), optimized.getLast());
        }
    }
}
