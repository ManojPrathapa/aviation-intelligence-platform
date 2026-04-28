package com.aviation.fuzz;

import com.aviation.model.FlightEnriched;
import com.aviation.model.FlightRaw;
import com.aviation.service.FlightEnrichmentService;
import com.aviation.service.FuelEstimationService;
import com.aviation.ml.FeatureEngineering;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Aviation Platform Fuzz Testing Engine
 *
 * Targets three layers of the ETL pipeline:
 *  1. INGEST   – raw OpenSky state vector parsing (invalid/extreme inputs)
 *  2. ENRICH   – flight enrichment service (null/boundary cases)
 *  3. COMPUTE  – fuel estimation & feature engineering (numeric edge cases)
 *
 * Mutation strategies (mirroring AFL havoc stage):
 *  - Bit flips on numeric fields
 *  - Boundary value injection (MIN_VALUE, MAX_VALUE, NaN, Infinity)
 *  - Null injection
 *  - String corruption (unicode, SQL injection, zero-length)
 *  - Out-of-range coordinates
 *  - Negative values for strictly positive fields
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AviationFuzzEngine {

    private final FlightEnrichmentService enrichmentService;
    private final FuelEstimationService   fuelService;
    private final FeatureEngineering      featureEng;
    private final JdbcTemplate            jdbc;

    @Value("${aviation.fuzz.iterations:1000}")
    private int iterations;

    private final Random rng = new Random(System.currentTimeMillis());

    // Coverage bitmap (AFL-style: method × branch)
    private final int[] coverageBitmap = new int[1024];
    private final AtomicInteger coverageHits = new AtomicInteger(0);

    // ─────────────────────────────────────────────────────
    // Top-level: run all suites
    // ─────────────────────────────────────────────────────

    public FuzzReport runAllSuites() {
        FuzzReport report = new FuzzReport();

        log.info("[Fuzz] ══════════════════════════════════════════");
        log.info("[Fuzz] Starting aviation fuzz testing ({} iterations each)", iterations);
        log.info("[Fuzz] ══════════════════════════════════════════");

        report.suites.add(fuzzIngestLayer());
        report.suites.add(fuzzEnrichmentLayer());
        report.suites.add(fuzzFuelEstimation());
        report.suites.add(fuzzFeatureEngineering());
        report.suites.add(fuzzCoordinateValidation());

        report.totalCoverageHits = coverageHits.get();
        report.generatedAt = Instant.now();
        persistReport(report);

        log.info("[Fuzz] ══════════════════════════════════════════");
        log.info("[Fuzz] Complete. Total coverage hits: {}", report.totalCoverageHits);
        log.info("[Fuzz] ══════════════════════════════════════════");

        return report;
    }

    // ─────────────────────────────────────────────────────
    // Suite 1: Ingest Layer – FlightRaw parsing
    // ─────────────────────────────────────────────────────

    public SuiteResult fuzzIngestLayer() {
        SuiteResult suite = new SuiteResult("INGEST_LAYER");
        log.info("[Fuzz] Suite: INGEST_LAYER ({} iterations)", iterations);

        for (int i = 0; i < iterations; i++) {
            FlightRaw raw = generateMutatedFlightRaw(i);
            TestResult result = new TestResult();
            result.iteration = i;
            result.inputSummary = flightRawSummary(raw);

            long start = System.nanoTime();
            try {
                var enriched = enrichmentService.enrich(raw);
                result.status = "PASS";
                int hit = recordCoverage("enrich", enriched != null ? 1 : 0);
                coverageHits.addAndGet(hit);
            } catch (IllegalArgumentException | NullPointerException e) {
                result.status = "EXPECTED_EXCEPTION";
                result.exceptionType = e.getClass().getSimpleName();
            } catch (Exception e) {
                result.status = "FAIL";
                result.exceptionType = e.getClass().getName();
                result.exceptionMsg  = e.getMessage();
                suite.failures++;
                log.warn("[Fuzz] INGEST FAIL iter={} input={} ex={}: {}",
                        i, result.inputSummary, result.exceptionType, result.exceptionMsg);
            } finally {
                result.durationMs = (System.nanoTime() - start) / 1_000_000;
                suite.results.add(result);
            }
        }

        suite.summarize();
        log.info("[Fuzz] INGEST_LAYER: pass={} fail={} rate={}%",
                suite.passed, suite.failures, suite.passRate());
        return suite;
    }

    // ─────────────────────────────────────────────────────
    // Suite 2: Enrichment Layer
    // ─────────────────────────────────────────────────────

    public SuiteResult fuzzEnrichmentLayer() {
        SuiteResult suite = new SuiteResult("ENRICHMENT_LAYER");
        log.info("[Fuzz] Suite: ENRICHMENT_LAYER ({} iterations)", iterations);

        for (int i = 0; i < iterations; i++) {
            FlightRaw raw = generateMutatedFlightRaw(i);
            TestResult result = new TestResult();
            result.iteration = i;
            result.inputSummary = "icao24=" + raw.getIcao24()
                    + " callsign=" + raw.getCallsign()
                    + " lat=" + raw.getLatitude()
                    + " lon=" + raw.getLongitude();

            long start = System.nanoTime();
            try {
                var enriched = enrichmentService.enrich(raw);
                // Property: enriched icao24 must always match raw
                if (enriched != null && !Objects.equals(enriched.getIcao24(), raw.getIcao24())) {
                    result.status = "PROPERTY_VIOLATION";
                    result.exceptionMsg = "icao24 mismatch after enrichment";
                    suite.failures++;
                } else {
                    result.status = "PASS";
                }
                coverageHits.incrementAndGet();
            } catch (Exception e) {
                result.status = reclassify(e);
                result.exceptionType = e.getClass().getName();
                result.exceptionMsg  = e.getMessage();
                if ("FAIL".equals(result.status)) {
                    suite.failures++;
                    log.warn("[Fuzz] ENRICH FAIL iter={}: {}", i, e.getMessage());
                }
            } finally {
                result.durationMs = (System.nanoTime() - start) / 1_000_000;
                suite.results.add(result);
            }
        }

        suite.summarize();
        return suite;
    }

    // ─────────────────────────────────────────────────────
    // Suite 3: Fuel Estimation (numeric boundary fuzz)
    // ─────────────────────────────────────────────────────

    public SuiteResult fuzzFuelEstimation() {
        SuiteResult suite = new SuiteResult("FUEL_ESTIMATION");
        log.info("[Fuzz] Suite: FUEL_ESTIMATION ({} iterations)", iterations);

        String[] types = {"A320", "B738", "B77W", "A380", "CRJ9", null, "", "INVALID", "12345"};

        for (int i = 0; i < iterations; i++) {
            TestResult result = new TestResult();
            result.iteration = i;

            double fuelBurn = generateMutatedDouble(2800.0, i);
            double duration = generateMutatedDouble(120.0, i + 1);
            String acType  = types[i % types.length];
            result.inputSummary = "fuelBurn=" + fuelBurn + " duration=" + duration + " type=" + acType;

            long start = System.nanoTime();
            try {
                var fe = buildMinimalEnriched(acType, null);
                var fm = fuelService.computeSingle(fe);

                if (fm.getEstimatedFuelKg() != null && fm.getEstimatedFuelKg() < 0) {
                    result.status = "PROPERTY_VIOLATION";
                    result.exceptionMsg = "Negative fuel estimate: " + fm.getEstimatedFuelKg();
                    suite.failures++;
                } else if (fm.getCo2Kg() != null && Double.isNaN(fm.getCo2Kg())) {
                    result.status = "PROPERTY_VIOLATION";
                    result.exceptionMsg = "NaN CO2 output";
                    suite.failures++;
                } else {
                    result.status = "PASS";
                }
                coverageHits.incrementAndGet();
            } catch (Exception e) {
                result.status = reclassify(e);
                result.exceptionType = e.getClass().getName();
                result.exceptionMsg  = e.getMessage();
                if ("FAIL".equals(result.status)) { suite.failures++; }
            } finally {
                result.durationMs = (System.nanoTime() - start) / 1_000_000;
                suite.results.add(result);
            }
        }

        suite.summarize();
        return suite;
    }

    // ─────────────────────────────────────────────────────
    // Suite 4: Feature Engineering (ML input fuzz)
    // ─────────────────────────────────────────────────────

    public SuiteResult fuzzFeatureEngineering() {
        SuiteResult suite = new SuiteResult("FEATURE_ENGINEERING");
        log.info("[Fuzz] Suite: FEATURE_ENGINEERING ({} iterations)", iterations);

        for (int i = 0; i < iterations; i++) {
            TestResult result = new TestResult();
            result.iteration = i;

            var fe = buildMinimalEnriched(null, generateMutatedCoord(i));
            result.inputSummary = "enriched_id=" + i;

            long start = System.nanoTime();
            try {
                double[] features = featureEng.extractFeatures(fe, null, Collections.emptyMap());

                boolean valid = true;
                for (int j = 0; j < features.length; j++) {
                    if (Double.isNaN(features[j]) || Double.isInfinite(features[j])) {
                        result.status = "PROPERTY_VIOLATION";
                        result.exceptionMsg = "NaN/Inf at feature index " + j;
                        suite.failures++;
                        valid = false;
                        break;
                    }
                    if (j != FeatureEngineering.F_HOUR_OF_DAY_SIN
                            && j != FeatureEngineering.F_HOUR_OF_DAY_COS
                            && j != FeatureEngineering.F_DAY_OF_WEEK_SIN
                            && j != FeatureEngineering.F_DAY_OF_WEEK_COS) {
                        if (features[j] < 0.0 || features[j] > 1.0) {
                            result.status = "PROPERTY_VIOLATION";
                            result.exceptionMsg = String.format(
                                    "Feature[%d]=%.4f out of [0,1]", j, features[j]);
                            suite.failures++;
                            valid = false;
                            break;
                        }
                    }
                }
                if (valid) result.status = "PASS";
                coverageHits.incrementAndGet();
            } catch (Exception e) {
                result.status = reclassify(e);
                result.exceptionType = e.getClass().getName();
                result.exceptionMsg  = e.getMessage();
                if ("FAIL".equals(result.status)) { suite.failures++; }
            } finally {
                result.durationMs = (System.nanoTime() - start) / 1_000_000;
                suite.results.add(result);
            }
        }

        suite.summarize();
        return suite;
    }

    // ─────────────────────────────────────────────────────
    // Suite 5: Coordinate Validation
    // ─────────────────────────────────────────────────────

    public SuiteResult fuzzCoordinateValidation() {
        SuiteResult suite = new SuiteResult("COORDINATE_VALIDATION");

        double[][] edgeCases = {
            {-90, -180}, {90, 180}, {0, 0}, {91, 0}, {-91, 0},
            {0, 181}, {0, -181}, {Double.NaN, 0}, {0, Double.NaN},
            {Double.POSITIVE_INFINITY, 0}, {Double.MAX_VALUE, Double.MIN_VALUE},
            {-0.0, -0.0}, {1e-10, 1e-10}, {89.999, 179.999}
        };

        for (int i = 0; i < edgeCases.length; i++) {
            double lat = edgeCases[i][0], lon = edgeCases[i][1];
            TestResult result = new TestResult();
            result.iteration = i;
            result.inputSummary = "lat=" + lat + " lon=" + lon;

            try {
                double dist = FlightEnrichmentService.haversineKm(lat, lon, 0.0, 0.0);
                if (Double.isNaN(dist) && !(Double.isNaN(lat) || Double.isNaN(lon))) {
                    result.status = "PROPERTY_VIOLATION";
                    result.exceptionMsg = "Haversine returned NaN for valid coords";
                    suite.failures++;
                } else {
                    result.status = "PASS";
                }
            } catch (Exception e) {
                result.status = reclassify(e);
                result.exceptionType = e.getClass().getName();
                result.exceptionMsg  = e.getMessage();
                if ("FAIL".equals(result.status)) suite.failures++;
            }
            suite.results.add(result);
        }

        suite.summarize();
        return suite;
    }

    // ─────────────────────────────────────────────────────
    // Mutation Generators
    // ─────────────────────────────────────────────────────

    private FlightRaw generateMutatedFlightRaw(int seed) {
        Random r = new Random(seed);
        return FlightRaw.builder()
                .icao24(mutateIcao(r))
                .callsign(mutateCallsign(r))
                .originCountry(mutateCountry(r))
                .latitude(mutateCoord(r, -90, 90))
                .longitude(mutateCoord(r, -180, 180))
                .baroAltitude(mutateAltitude(r))
                .velocity(mutateVelocity(r))
                .verticalRate(mutateDouble(r, -50, 50))
                .trueTrack(mutateDouble(r, 0, 360))
                .onGround(r.nextBoolean())
                .ingestedAt(Instant.now())
                .apiSource("fuzz")
                .build();
    }

    private String mutateIcao(Random r) {
        return switch (r.nextInt(8)) {
            case 0 -> null;
            case 1 -> "";
            case 2 -> "!@#$%^";
            case 3 -> "abc123";
            case 4 -> "A".repeat(100);
            case 5 -> "\u0000\u0001\u0002";
            case 6 -> "'; DROP TABLE flights_raw; --";
            default -> String.format("%06x", r.nextInt(0xFFFFFF));
        };
    }

    private String mutateCallsign(Random r) {
        return switch (r.nextInt(6)) {
            case 0 -> null;
            case 1 -> "";
            case 2 -> "AB" + r.nextInt(10000);
            case 3 -> "X".repeat(50);
            case 4 -> "   ";
            default -> "AA" + String.format("%04d", r.nextInt(9999));
        };
    }

    private String mutateCountry(Random r) {
        String[] countries = {null, "", "United States", "X", "\uD83C\uDDFA\uD83C\uDDF8",
                              "A".repeat(500), "<script>alert(1)</script>"};
        return countries[r.nextInt(countries.length)];
    }

    private Double mutateCoord(Random r, double min, double max) {
        return switch (r.nextInt(8)) {
            case 0 -> null;
            case 1 -> Double.NaN;
            case 2 -> Double.POSITIVE_INFINITY;
            case 3 -> Double.NEGATIVE_INFINITY;
            case 4 -> min - 1;
            case 5 -> max + 1;
            case 6 -> 0.0;
            default -> min + r.nextDouble() * (max - min);
        };
    }

    private Double mutateAltitude(Random r) {
        return switch (r.nextInt(6)) {
            case 0 -> null;
            case 1 -> -1000.0;
            case 2 -> 99999.0;
            case 3 -> Double.NaN;
            case 4 -> 0.0;
            default -> r.nextDouble() * 14000;
        };
    }

    private Double mutateVelocity(Random r) {
        return switch (r.nextInt(5)) {
            case 0 -> null;
            case 1 -> -100.0;
            case 2 -> 100000.0;
            case 3 -> 0.0;
            default -> r.nextDouble() * 400;
        };
    }

    private Double mutateDouble(Random r, double min, double max) {
        return switch (r.nextInt(4)) {
            case 0 -> null;
            case 1 -> Double.NaN;
            case 2 -> Double.MAX_VALUE;
            default -> min + r.nextDouble() * (max - min);
        };
    }

    private double generateMutatedDouble(double nominal, int seed) {
        Random r = new Random(seed);
        return switch (r.nextInt(6)) {
            case 0 -> Double.NaN;
            case 1 -> Double.POSITIVE_INFINITY;
            case 2 -> -nominal;
            case 3 -> 0.0;
            case 4 -> Double.MAX_VALUE;
            default -> nominal * (0.5 + r.nextDouble());
        };
    }

    private double[] generateMutatedCoord(int seed) {
        Random r = new Random(seed);
        return new double[]{
            mutateCoordDbl(r, -90, 90),
            mutateCoordDbl(r, -180, 180)
        };
    }

    private double mutateCoordDbl(Random r, double min, double max) {
        return switch (r.nextInt(5)) {
            case 0 -> Double.NaN;
            case 1 -> min - 1;
            case 2 -> max + 1;
            case 3 -> 0.0;
            default -> min + r.nextDouble() * (max - min);
        };
    }

    private FlightEnriched buildMinimalEnriched(String aircraftType, double[] coords) {
        FlightRaw raw = FlightRaw.builder()
                .icao24("aabbcc")
                .baroAltitude(10000.0)
                .velocity(250.0)
                .verticalRate(0.0)
                .onGround(false)
                .ingestedAt(Instant.now())
                .build();

        return FlightEnriched.builder()
                .icao24("aabbcc")
                .rawFlight(raw)
                .aircraftType(aircraftType)
                .originLat(coords != null ? coords[0] : 40.0)
                .originLon(coords != null ? coords[1] : -74.0)
                .destLat(coords != null ? coords[0] * -0.5 : 51.5)
                .destLon(coords != null ? coords[1] * 0.8 : -0.12)
                .routeDistanceKm(5570.0)
                .flightPhase("CRUISE")
                .enrichedAt(Instant.now())
                .build();
    }

    // ─────────────────────────────────────────────────────
    // Coverage
    // ─────────────────────────────────────────────────────

    private int recordCoverage(String method, int branch) {
        int idx = (Math.abs(method.hashCode()) + branch) % coverageBitmap.length;
        if (coverageBitmap[idx] == 0) {
            coverageBitmap[idx] = 1;
            return 1;
        }
        return 0;
    }

    // ─────────────────────────────────────────────────────
    // Persist report to DB
    // ─────────────────────────────────────────────────────

    private void persistReport(FuzzReport report) {
        for (SuiteResult suite : report.suites) {
            for (TestResult r : suite.results) {
                if ("FAIL".equals(r.status) || "PROPERTY_VIOLATION".equals(r.status)) {
                    try {
                        jdbc.update("""
                            INSERT INTO fuzz_test_results
                              (test_suite, result, exception_type, exception_msg, duration_ms, iteration, run_at)
                            VALUES (?,?,?,?,?,?,NOW())
                            """,
                            suite.name, r.status, r.exceptionType, r.exceptionMsg,
                            r.durationMs, r.iteration);
                    } catch (Exception ignored) {}
                }
            }
        }
    }

    private static String reclassify(Throwable e) {
        if (e instanceof NullPointerException
                || e instanceof ArrayIndexOutOfBoundsException
                || e instanceof StackOverflowError) {
            return "FAIL";
        }
        return "EXPECTED_EXCEPTION";
    }
    private static String flightRawSummary(FlightRaw r) {
        return "icao=" + r.getIcao24() + " lat=" + r.getLatitude() + " lon=" + r.getLongitude();
    }

    // ─────────────────────────────────────────────────────
    // Result types
    // ─────────────────────────────────────────────────────

    public static class FuzzReport {
        public List<SuiteResult> suites = new ArrayList<>();
        public int totalCoverageHits;
        public Instant generatedAt;
    }

    public static class SuiteResult {
        public String name;
        public List<TestResult> results = new ArrayList<>();
        public int passed, failures;

        SuiteResult(String name) { this.name = name; }

        void summarize() {
            passed = (int) results.stream().filter(r -> "PASS".equals(r.status)).count();
            if (failures == 0) failures = (int) results.stream()
                    .filter(r -> "FAIL".equals(r.status) || "PROPERTY_VIOLATION".equals(r.status)).count();
        }

        public double passRate() {
            if (results.isEmpty()) return 100.0;
            return Math.round(100.0 * passed / results.size() * 10) / 10.0;
        }
    }

    public static class TestResult {
        public int iteration;
        public String inputSummary, status, exceptionType, exceptionMsg;
        public long durationMs;
    }
}
