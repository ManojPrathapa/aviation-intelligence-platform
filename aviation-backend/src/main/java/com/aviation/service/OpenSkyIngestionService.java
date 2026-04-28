package com.aviation.service;

import com.aviation.model.FlightRaw;
import com.aviation.repository.FlightRawRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Instant;
import java.util.*;

/**
 * Ingests live flight state vectors from the OpenSky Network REST API.
 */
@Slf4j
@Service
public class OpenSkyIngestionService {

    private final FlightRawRepository flightRawRepository;
    private final ObjectMapper objectMapper;
    private final IngestionLogService ingestionLogService;
    private final WebClient openSkyWebClient;

    @Value("${aviation.api.opensky.username:}")
    private String username;

    @Value("${aviation.api.opensky.password:}")
    private String password;

    public OpenSkyIngestionService(
            FlightRawRepository flightRawRepository,
            ObjectMapper objectMapper,
            IngestionLogService ingestionLogService,
            @Qualifier("openSkyWebClient") WebClient openSkyWebClient) {
        this.flightRawRepository = flightRawRepository;
        this.objectMapper = objectMapper;
        this.ingestionLogService = ingestionLogService;
        this.openSkyWebClient = openSkyWebClient;
    }

    @Transactional
    public int ingestLiveFlights() {
        long start = System.currentTimeMillis();
        log.info("[OpenSky] Starting live flight ingestion...");

        try {
            String endpoint = buildEndpoint();
            String rawResponse = openSkyWebClient
                    .get()
                    .uri(endpoint)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();

            if (rawResponse == null || rawResponse.isBlank()) {
                log.warn("[OpenSky] Empty response received.");
                return 0;
            }

            List<FlightRaw> flights = parseStateVectors(rawResponse);
            List<FlightRaw> deduplicated = deduplicate(flights);

            List<FlightRaw> saved = flightRawRepository.saveAll(deduplicated);
            long duration = System.currentTimeMillis() - start;

            log.info("[OpenSky] Ingested {} flights ({} deduped) in {}ms",
                    flights.size(), deduplicated.size(), duration);

            ingestionLogService.logSuccess("opensky", flights.size(), saved.size(),
                    flights.size() - deduplicated.size(), duration);

            return saved.size();

        } catch (WebClientResponseException e) {
            log.error("[OpenSky] HTTP {} – {}", e.getStatusCode(), e.getMessage());
            ingestionLogService.logError("opensky", e.getMessage());
            return 0;
        } catch (Exception e) {
            log.error("[OpenSky] Ingestion failed: {}", e.getMessage(), e);
            ingestionLogService.logError("opensky", e.getMessage());
            return 0;
        }
    }

    @Transactional
    public int ingestRegionalFlights(double minLat, double maxLat, double minLon, double maxLon) {
        try {
            String endpoint = String.format(
                    "/states/all?lamin=%.4f&lomin=%.4f&lamax=%.4f&lomax=%.4f",
                    minLat, minLon, maxLat, maxLon);

            String raw = openSkyWebClient.get()
                    .uri(endpoint)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();

            List<FlightRaw> flights = parseStateVectors(raw);
            List<FlightRaw> saved = flightRawRepository.saveAll(deduplicate(flights));
            log.info("[OpenSky] Regional ingest: {} flights saved", saved.size());
            return saved.size();

        } catch (Exception e) {
            log.error("[OpenSky] Regional ingest failed: {}", e.getMessage());
            return 0;
        }
    }

    private String buildEndpoint() {
        return "/states/all";
    }

    private List<FlightRaw> parseStateVectors(String json) throws Exception {
        JsonNode root = objectMapper.readTree(json);
        JsonNode states = root.path("states");

        List<FlightRaw> flights = new ArrayList<>();
        Instant now = Instant.now();

        if (states.isNull() || !states.isArray()) {
            log.warn("[OpenSky] No states array in response.");
            return flights;
        }

        for (JsonNode state : states) {
            try {
                FlightRaw flight = parseStateVector(state, now);
                if (isValidFlight(flight)) {
                    flights.add(flight);
                }
            } catch (Exception e) {
                log.trace("[OpenSky] Failed to parse state vector: {}", e.getMessage());
            }
        }
        return flights;
    }

    private FlightRaw parseStateVector(JsonNode sv, Instant capturedAt) {
        Map<String, Object> rawJson = new HashMap<>();
        rawJson.put("raw_state", sv.toString());

        String callsign = sv.size() > 1 && !sv.get(1).isNull()
                ? sv.get(1).asText("").trim() : null;

        return FlightRaw.builder()
                .icao24(getStr(sv, 0))
                .callsign(callsign != null && callsign.isBlank() ? null : callsign)
                .originCountry(getStr(sv, 2))
                .longitude(getDbl(sv, 5))
                .latitude(getDbl(sv, 6))
                .baroAltitude(getDbl(sv, 7))
                .onGround(sv.size() > 8 && !sv.get(8).isNull() && sv.get(8).asBoolean())
                .velocity(getDbl(sv, 9))
                .trueTrack(getDbl(sv, 10))
                .verticalRate(getDbl(sv, 11))
                .geoAltitude(getDbl(sv, 13))
                .squawk(getStr(sv, 14))
                .positionSource(sv.size() > 16 && !sv.get(16).isNull() ? sv.get(16).asInt() : null)
                .rawJson(rawJson)
                .ingestedAt(capturedAt)
                .apiSource("opensky")
                .build();
    }

    private boolean isValidFlight(FlightRaw f) {
        return f.getIcao24() != null && !f.getIcao24().isBlank()
                && f.getLatitude() != null && f.getLongitude() != null
                && f.getLatitude() >= -90 && f.getLatitude() <= 90
                && f.getLongitude() >= -180 && f.getLongitude() <= 180;
    }

    private List<FlightRaw> deduplicate(List<FlightRaw> flights) {
        Instant cutoff = Instant.now().minusSeconds(25);
        List<FlightRaw> unique = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        for (FlightRaw f : flights) {
            if (!seen.contains(f.getIcao24())) {
                if (!flightRawRepository.existsByIcao24AndIngestedAtAfter(f.getIcao24(), cutoff)) {
                    unique.add(f);
                }
                seen.add(f.getIcao24());
            }
        }
        return unique;
    }

    private String getStr(JsonNode arr, int idx) {
        return (arr.size() > idx && !arr.get(idx).isNull()) ? arr.get(idx).asText() : null;
    }

    private Double getDbl(JsonNode arr, int idx) {
        return (arr.size() > idx && !arr.get(idx).isNull()) ? arr.get(idx).asDouble() : null;
    }

    /**
     * Delete raw flight records older than the given cutoff.
     * Called by DataIngestionScheduler for daily cleanup.
     */
    @org.springframework.transaction.annotation.Transactional
    public int deleteOlderThan(Instant cutoff) {
        try {
            int deleted = flightRawRepository.deleteOlderThan(cutoff);
            log.info("[OpenSky] Deleted {} raw records older than {}", deleted, cutoff);
            return deleted;
        } catch (Exception e) {
            log.error("[OpenSky] Cleanup failed: {}", e.getMessage());
            return 0;
        }
    }
}
