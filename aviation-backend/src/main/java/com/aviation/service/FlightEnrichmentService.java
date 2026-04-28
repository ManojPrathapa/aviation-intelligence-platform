package com.aviation.service;

import com.aviation.model.FlightEnriched;
import com.aviation.model.FlightRaw;
import com.aviation.repository.FlightEnrichedRepository;
import com.aviation.repository.FlightRawRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Enrichment pipeline: takes raw OpenSky flight records and joins them with:
 *   - AviationStack API  → airline name, aircraft model, route info
 *   - Local airport DB   → lat/lon, full name
 *   - Local aircraft DB  → fuel burn rates, model name
 *
 * Results are stored in flights_enriched for downstream metrics + ML.
 */
@Slf4j
@Service
public class FlightEnrichmentService {

    private final FlightRawRepository rawRepo;
    private final FlightEnrichedRepository enrichedRepo;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbc;
    private final WebClient aviationStackClient;

    @Value("${aviation.api.aviationstack.key:demo}")
    private String apiKey;

    // In-memory cache for callsign → enrichment data (TTL managed externally)
    private final Map<String, EnrichmentCache> callsignCache = new ConcurrentHashMap<>();

    public FlightEnrichmentService(
            FlightRawRepository rawRepo,
            FlightEnrichedRepository enrichedRepo,
            ObjectMapper objectMapper,
            JdbcTemplate jdbc,
            @Qualifier("aviationStackWebClient") WebClient aviationStackClient) {
        this.rawRepo = rawRepo;
        this.enrichedRepo = enrichedRepo;
        this.objectMapper = objectMapper;
        this.jdbc = jdbc;
        this.aviationStackClient = aviationStackClient;
    }

    /**
     * Enrich all raw flights ingested in the last N minutes that haven't been enriched yet.
     */
    @Transactional
    public int enrichRecentFlights(int lookbackMinutes) {
        Instant since = Instant.now().minusSeconds(lookbackMinutes * 60L);

        List<FlightRaw> rawFlights = rawRepo.findActiveFlightsSince(since);
        log.info("[Enrichment] Processing {} raw flights from last {}min", rawFlights.size(), lookbackMinutes);

        int enriched = 0;
        for (FlightRaw raw : rawFlights) {
            try {
                FlightEnriched fe = enrich(raw);
                enrichedRepo.save(fe);
                enriched++;
            } catch (Exception e) {
                log.debug("[Enrichment] Failed for {}: {}", raw.getIcao24(), e.getMessage());
            }
        }

        log.info("[Enrichment] Enriched {}/{} flights", enriched, rawFlights.size());
        return enriched;
    }

    /**
     * Enrich a single FlightRaw record with all available metadata.
     */
    public FlightEnriched enrich(FlightRaw raw) {
        String callsign = raw.getCallsign();
        FlightEnriched.FlightEnrichedBuilder builder = FlightEnriched.builder()
                .rawFlight(raw)
                .icao24(raw.getIcao24())
                .callsign(callsign)
                .flightPhase(detectFlightPhase(raw))
                .enrichedAt(Instant.now());

        // 1. Try cache first
        if (callsign != null && callsignCache.containsKey(callsign)) {
            EnrichmentCache cached = callsignCache.get(callsign);
            if (!cached.isExpired()) {
                applyCache(builder, cached);
                return builder.build();
            }
            callsignCache.remove(callsign);
        }

        // 2. Look up airport data from local DB
        if (callsign != null && callsign.length() >= 6) {
            try {
                enrichFromLocalDb(builder, raw, callsign);
            } catch (Exception e) {
                log.trace("[Enrichment] Local DB lookup failed for {}", callsign);
            }
        }

        // 3. AviationStack API (if configured)
        if (callsign != null && !apiKey.equals("demo")) {
            try {
                EnrichmentCache apiData = fetchFromAviationStack(callsign);
                if (apiData != null) {
                    applyCache(builder, apiData);
                    callsignCache.put(callsign, apiData);
                }
            } catch (Exception e) {
                log.trace("[Enrichment] AviationStack lookup failed for {}", callsign);
            }
        }

        return builder.build();
    }

    // ─────────────────────────────────────────────────────
    // Flight Phase Detection
    // ─────────────────────────────────────────────────────

    private String detectFlightPhase(FlightRaw raw) {
        if (Boolean.TRUE.equals(raw.getOnGround())) return "GROUND";
        Double alt = raw.getBaroAltitude();
        Double vr  = raw.getVerticalRate();
        if (alt == null) return "UNKNOWN";
        if (vr != null && vr > 2.0 && alt < 8000)  return "CLIMB";
        if (vr != null && vr < -2.0 && alt < 8000) return "DESCENT";
        if (alt >= 8000)                             return "CRUISE";
        return "TRANSITION";
    }

    // ─────────────────────────────────────────────────────
    // Local DB enrichment
    // ─────────────────────────────────────────────────────

    private void enrichFromLocalDb(FlightEnriched.FlightEnrichedBuilder builder,
                                   FlightRaw raw, String callsign) {
        String airlineIata = callsign.length() >= 2 ? callsign.substring(0, 2).toUpperCase() : null;

        if (airlineIata != null) {
            try {
                Map<String, Object> airline = jdbc.queryForMap(
                        "SELECT name FROM airlines WHERE iata_code = ?", airlineIata);
                builder.airlineIata(airlineIata)
                       .airlineName((String) airline.get("name"));
            } catch (Exception ignored) {}
        }
    }

    // ─────────────────────────────────────────────────────
    // AviationStack API enrichment
    // ─────────────────────────────────────────────────────

    private EnrichmentCache fetchFromAviationStack(String callsign) {
        try {
            String response = aviationStackClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/flights")
                            .queryParam("access_key", apiKey)
                            .queryParam("flight_iata", callsign)
                            .build())
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();

            if (response == null) return null;
            JsonNode root = objectMapper.readTree(response);
            JsonNode data = root.path("data");

            if (!data.isArray() || data.isEmpty()) return null;
            JsonNode flight = data.get(0);

            EnrichmentCache cache = new EnrichmentCache();
            cache.airlineName  = flight.path("airline").path("name").asText(null);
            cache.airlineIata  = flight.path("airline").path("iata").asText(null);
            cache.aircraftModel = flight.path("aircraft").path("registration").asText(null);
            cache.aircraftType = flight.path("aircraft").path("iata").asText(null);
            cache.originAirport = flight.path("departure").path("iata").asText(null);
            cache.destAirport   = flight.path("arrival").path("iata").asText(null);
            cache.originAirportName = flight.path("departure").path("airport").asText(null);
            cache.destAirportName   = flight.path("arrival").path("airport").asText(null);
            cache.expiresAt = Instant.now().plusSeconds(300);

            enrichAirportCoords(cache);
            return cache;
        } catch (Exception e) {
            log.trace("[Enrichment] AviationStack parse failed: {}", e.getMessage());
            return null;
        }
    }

    private void enrichAirportCoords(EnrichmentCache cache) {
        if (cache.originAirport != null) {
            try {
                Map<String, Object> ap = jdbc.queryForMap(
                        "SELECT latitude, longitude FROM airports WHERE iata_code = ?",
                        cache.originAirport);
                cache.originLat = (Double) ap.get("latitude");
                cache.originLon = (Double) ap.get("longitude");
            } catch (Exception ignored) {}
        }
        if (cache.destAirport != null) {
            try {
                Map<String, Object> ap = jdbc.queryForMap(
                        "SELECT latitude, longitude FROM airports WHERE iata_code = ?",
                        cache.destAirport);
                cache.destLat = (Double) ap.get("latitude");
                cache.destLon = (Double) ap.get("longitude");
            } catch (Exception ignored) {}
        }
        if (cache.originLat != null && cache.destLat != null) {
            cache.routeDistanceKm = haversineKm(
                    cache.originLat, cache.originLon, cache.destLat, cache.destLon);
        }
    }

    private void applyCache(FlightEnriched.FlightEnrichedBuilder builder, EnrichmentCache c) {
        builder.airlineName(c.airlineName)
               .airlineIata(c.airlineIata)
               .aircraftModel(c.aircraftModel)
               .aircraftType(c.aircraftType)
               .originAirport(c.originAirport)
               .destAirport(c.destAirport)
               .originAirportName(c.originAirportName)
               .destAirportName(c.destAirportName)
               .originLat(c.originLat)
               .originLon(c.originLon)
               .destLat(c.destLat)
               .destLon(c.destLon)
               .routeDistanceKm(c.routeDistanceKm);
    }

    // ─────────────────────────────────────────────────────
    // Haversine distance formula
    // ─────────────────────────────────────────────────────

    public static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    // ─────────────────────────────────────────────────────
    // Cache DTO
    // ─────────────────────────────────────────────────────

    private static class EnrichmentCache {
        String airlineName, airlineIata, aircraftModel, aircraftType;
        String originAirport, destAirport, originAirportName, destAirportName;
        Double originLat, originLon, destLat, destLon, routeDistanceKm;
        Instant expiresAt = Instant.now().plusSeconds(300);

        boolean isExpired() { return Instant.now().isAfter(expiresAt); }
    }
}
