package com.tripthread.domain.ai.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.tripthread.domain.ai.optimization.RouteOptimizer;
import com.tripthread.domain.ai.optimization.RouteOptimizer.Stop;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

class ItineraryBenchmarkTest {

    private static final String FIXTURE = "/benchmark/itineraries.csv";
    private static final String FIXTURE_HEADER = "case_id,kind,day,visit_order,place_id,latitude,longitude";
    private static final Path REPORT_DIRECTORY = Path.of("target", "itinerary-benchmark");
    private static final double DISTANCE_TOLERANCE_KM = 1e-6;

    @Test
    void measuresDistanceAndVerifiesEachDay() throws IOException {
        List<BenchmarkCase> cases = readCases();
        assertThat(cases).extracting(BenchmarkCase::kind)
                .as("%s must contain cases of both kinds", FIXTURE)
                .contains(Kind.values());

        List<Result> results = new ArrayList<>();
        SoftAssertions checks = new SoftAssertions();
        for (BenchmarkCase benchmarkCase : cases) {
            for (Mode mode : Mode.values()) {
                results.add(evaluate(benchmarkCase, mode, checks));
            }
        }

        writeReports(results);
        checks.assertAll();
    }

    @Test
    void improvesAKnownDetourInBothModes() {
        Stop start = new Stop(1, 0, 1);
        Stop farEast = new Stop(2, 0, 5);
        Stop west = new Stop(3, 0, 0);
        Stop east = new Stop(4, 0, 3);
        List<Stop> original = List.of(start, farEast, west, east);
        double beforeKm = RouteOptimizer.distanceKm(original);
        List<Stop> free = RouteOptimizer.optimize(original, false, false);
        List<Stop> fixed = RouteOptimizer.optimize(original, true, false);

        // The original legs span 4, 5, and 3 degrees of longitude along the equator.
        assertThat(beforeKm).isCloseTo(1334.34, within(0.1));
        assertThat(free).containsExactlyInAnyOrderElementsOf(original);
        assertThat(fixed).containsExactlyInAnyOrderElementsOf(original).startsWith(start);
        double fixedKm = RouteOptimizer.distanceKm(fixed);
        assertThat(fixedKm).isLessThan(beforeKm - DISTANCE_TOLERANCE_KM);
        assertThat(RouteOptimizer.distanceKm(free)).isLessThan(fixedKm - DISTANCE_TOLERANCE_KM);
    }

    private static List<BenchmarkCase> readCases() throws IOException {
        Map<String, BenchmarkCase> cases = new LinkedHashMap<>();
        try (InputStream input = ItineraryBenchmarkTest.class.getResourceAsStream(FIXTURE)) {
            if (input == null) {
                throw new IOException("Missing benchmark fixture " + FIXTURE);
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                String header = reader.readLine();
                if (header != null && header.startsWith("\uFEFF")) {
                    header = header.substring(1);
                }
                if (!FIXTURE_HEADER.equals(header)) {
                    throw new IOException("Expected header in " + FIXTURE + ": " + FIXTURE_HEADER);
                }
                int lineNumber = 1;
                String line;
                while ((line = reader.readLine()) != null) {
                    lineNumber++;
                    if (line.isBlank()) {
                        continue;
                    }
                    try {
                        addVisit(cases, line);
                    } catch (IllegalArgumentException e) {
                        throw new IOException("Invalid benchmark fixture at " + FIXTURE + ":" + lineNumber
                                + " (" + e.getMessage() + ")", e);
                    }
                }
            }
        }
        return List.copyOf(cases.values());
    }

    private static void addVisit(Map<String, BenchmarkCase> cases, String line) {
        String[] fields = line.split(",", -1);
        if (fields.length != 7) {
            throw new IllegalArgumentException("expected 7 columns");
        }
        String caseId = fields[0].strip();
        Kind kind = Kind.valueOf(fields[1].strip());
        int day = Integer.parseInt(fields[2].strip());
        int order = Integer.parseInt(fields[3].strip());
        long placeId = Long.parseLong(fields[4].strip());
        double latitude = Double.parseDouble(fields[5].strip());
        double longitude = Double.parseDouble(fields[6].strip());
        if (caseId.isEmpty() || day < 1 || order < 1 || placeId < 1) {
            throw new IllegalArgumentException("expected a case ID and positive day, visit order, and place ID");
        }
        if (!Double.isFinite(latitude) || Math.abs(latitude) > 90
                || !Double.isFinite(longitude) || Math.abs(longitude) > 180) {
            throw new IllegalArgumentException("invalid latitude or longitude");
        }
        BenchmarkCase benchmarkCase = cases.computeIfAbsent(caseId,
                id -> new BenchmarkCase(id, kind, new TreeMap<>()));
        if (benchmarkCase.kind() != kind) {
            throw new IllegalArgumentException("mixed kinds for case " + caseId);
        }
        SortedMap<Integer, Stop> visits = benchmarkCase.days().computeIfAbsent(day, ignored -> new TreeMap<>());
        if (visits.putIfAbsent(order, new Stop(placeId, latitude, longitude)) != null) {
            throw new IllegalArgumentException("duplicate visit order for case " + caseId + ", day " + day);
        }
    }

    private static Result evaluate(BenchmarkCase benchmarkCase, Mode mode, SoftAssertions checks) {
        double beforeKm = 0;
        double afterKm = 0;
        int visitCount = 0;
        String caseLabel = benchmarkCase.id() + " / " + mode;
        for (var day : benchmarkCase.days().entrySet()) {
            String label = caseLabel + " / day " + day.getKey();
            SortedMap<Integer, Stop> visits = day.getValue();
            assertThat(visits.lastKey()).as("%s visit orders must be consecutive from 1", label)
                    .isEqualTo(visits.size());
            List<Stop> original = List.copyOf(visits.values());
            List<Stop> optimized = RouteOptimizer.optimize(original, mode == Mode.FIXED_START, false);
            checks.assertThat(optimized).as("%s visits and coordinates", label)
                    .containsExactlyInAnyOrderElementsOf(original);
            if (mode == Mode.FIXED_START) {
                checks.assertThat(optimized).as("%s first visit", label).startsWith(original.getFirst());
            }
            double dayBeforeKm = RouteOptimizer.distanceKm(original);
            double dayAfterKm = RouteOptimizer.distanceKm(optimized);
            checks.assertThat(dayBeforeKm).as("%s original distance in km", label).isFinite().isNotNegative();
            checks.assertThat(dayAfterKm).as("%s optimized distance in km", label).isFinite().isNotNegative()
                    .isLessThanOrEqualTo(dayBeforeKm + DISTANCE_TOLERANCE_KM);
            beforeKm += dayBeforeKm;
            afterKm += dayAfterKm;
            visitCount += original.size();
        }
        checks.assertThat(afterKm).as("%s total optimized distance in km", caseLabel)
                .isLessThanOrEqualTo(beforeKm + DISTANCE_TOLERANCE_KM);
        return new Result(benchmarkCase.id(), benchmarkCase.kind(), mode,
                benchmarkCase.days().size(), visitCount, beforeKm, afterKm);
    }

    private static void writeReports(List<Result> results) throws IOException {
        List<String> details = new ArrayList<>();
        details.add("case_id,kind,mode,day_count,visit_count,before_km,after_km,reduction_km,reduction_pct,outcome");
        for (Result result : results) {
            String quotedId = "\"" + result.caseId().replace("\"", "\"\"") + "\"";
            details.add(String.format(Locale.ROOT, "%s,%s,%s,%d,%d,%.6f,%.6f,%.6f,%.6f,%s",
                    quotedId, result.kind(), result.mode(), result.dayCount(), result.visitCount(),
                    result.beforeKm(), result.afterKm(), result.beforeKm() - result.afterKm(),
                    reductionPercent(result.beforeKm(), result.afterKm()), result.outcome()));
        }

        List<String> summary = new ArrayList<>();
        summary.add("kind,mode,case_count,improved,tied,worsened,total_before_km,total_after_km,"
                + "total_reduction_km,total_reduction_pct");
        for (Kind kind : Kind.values()) {
            for (Mode mode : Mode.values()) {
                List<Result> group = results.stream()
                        .filter(result -> result.kind() == kind && result.mode() == mode)
                        .toList();
                summary.add(summarize(kind, mode, group));
            }
        }
        Files.createDirectories(REPORT_DIRECTORY);
        Files.write(REPORT_DIRECTORY.resolve("results.csv"), details, StandardCharsets.UTF_8);
        Files.write(REPORT_DIRECTORY.resolve("summary.csv"), summary, StandardCharsets.UTF_8);
    }

    private static String summarize(Kind kind, Mode mode, List<Result> results) {
        int improved = 0;
        int tied = 0;
        int worsened = 0;
        double beforeKm = 0;
        double afterKm = 0;
        for (Result result : results) {
            switch (result.outcome()) {
                case IMPROVED -> improved++;
                case TIED -> tied++;
                case WORSENED -> worsened++;
            }
            beforeKm += result.beforeKm();
            afterKm += result.afterKm();
        }
        return String.format(Locale.ROOT, "%s,%s,%d,%d,%d,%d,%.6f,%.6f,%.6f,%.6f",
                kind, mode, results.size(), improved, tied, worsened, beforeKm, afterKm,
                beforeKm - afterKm, reductionPercent(beforeKm, afterKm));
    }

    private static double reductionPercent(double beforeKm, double afterKm) {
        return beforeKm == 0 ? 0 : 100 * (beforeKm - afterKm) / beforeKm;
    }

    private enum Kind {
        AI_REPLAY, SYNTHETIC
    }

    private enum Mode {
        FREE_START, FIXED_START
    }

    private enum Outcome {
        IMPROVED, TIED, WORSENED
    }

    private record BenchmarkCase(String id, Kind kind, SortedMap<Integer, SortedMap<Integer, Stop>> days) {
    }

    private record Result(String caseId, Kind kind, Mode mode, int dayCount, int visitCount,
                          double beforeKm, double afterKm) {

        Outcome outcome() {
            double reductionKm = beforeKm - afterKm;
            if (reductionKm > DISTANCE_TOLERANCE_KM) {
                return Outcome.IMPROVED;
            }
            if (reductionKm < -DISTANCE_TOLERANCE_KM) {
                return Outcome.WORSENED;
            }
            return Outcome.TIED;
        }
    }
}
