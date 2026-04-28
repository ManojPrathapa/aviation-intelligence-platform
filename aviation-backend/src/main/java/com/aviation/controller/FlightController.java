package com.aviation.controller;

import com.aviation.dto.Dto.*;
import com.aviation.model.FlightRaw;
import com.aviation.repository.FlightRawRepository;
import com.aviation.service.OpenSkyIngestionService;
import io.micrometer.core.annotation.Timed;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * REST API for live flight data and raw ingestion stats.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/flights")
@RequiredArgsConstructor
@Tag(name = "Flights", description = "Live flight data and ingestion statistics")
public class FlightController {

    private final FlightRawRepository rawRepo;
    private final OpenSkyIngestionService openSkyService;

    // ─────────────────────────────────────────────────────
    // GET /api/v1/flights/live
    // ─────────────────────────────────────────────────────

    @GetMapping("/live")
    @Cacheable("liveFlights")
    @Timed("aviation.api.flights.live")
    @Operation(summary = "Get all currently active flights (last 60s)")
    public ResponseEntity<ApiResponse<List<LiveFlightDto>>> getLiveFlights() {
        Instant since = Instant.now().minusSeconds(60);
        List<FlightRaw> raw = rawRepo.findActiveFlightsSince(since);

        List<LiveFlightDto> dtos = raw.stream()
                .map(this::toDto)
                .collect(Collectors.toList());

        return ResponseEntity.ok(ApiResponse.ok(dtos, dtos.size()));
    }

    // ─────────────────────────────────────────────────────
    // GET /api/v1/flights/{icao24}
    // ─────────────────────────────────────────────────────

    @GetMapping("/{icao24}")
    @Operation(summary = "Get flight history for a specific aircraft by ICAO24")
    public ResponseEntity<ApiResponse<List<LiveFlightDto>>> getFlightByIcao(
            @PathVariable String icao24,
            @RequestParam(defaultValue = "20") int limit) {

        List<FlightRaw> records = rawRepo.findByIcao24OrderByIngestedAtDesc(icao24)
                .stream().limit(limit).collect(Collectors.toList());

        if (records.isEmpty()) {
            return ResponseEntity.ok(ApiResponse.<List<LiveFlightDto>>error(
                    "No records found for ICAO24: " + icao24));
        }
        return ResponseEntity.ok(ApiResponse.ok(
                records.stream().map(this::toDto).collect(Collectors.toList())));
    }

    // ─────────────────────────────────────────────────────
    // GET /api/v1/flights/stats/countries
    // ─────────────────────────────────────────────────────

    @GetMapping("/stats/countries")
    @Operation(summary = "Top countries by active flight count (last 1h)")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getTopCountries() {
        List<Object[]> rows = rawRepo.topCountriesLastHour();
        List<Map<String, Object>> result = rows.stream()
                .map(r -> Map.<String, Object>of(
                        "country", r[0] != null ? r[0] : "Unknown",
                        "count",   r[1]))
                .collect(Collectors.toList());
        return ResponseEntity.ok(ApiResponse.ok(result, result.size()));
    }

    // ─────────────────────────────────────────────────────
    // GET /api/v1/flights/stats/summary
    // ─────────────────────────────────────────────────────

    @GetMapping("/stats/summary")
    @Operation(summary = "Ingestion statistics: counts over time windows")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getIngestionSummary() {
        Instant now = Instant.now();
        Map<String, Object> stats = Map.of(
                "lastHour",  rawRepo.countIngestedBetween(now.minusSeconds(3600), now),
                "last6h",    rawRepo.countIngestedBetween(now.minusSeconds(21600), now),
                "last24h",   rawRepo.countIngestedBetween(now.minusSeconds(86400), now),
                "total",     rawRepo.count(),
                "generatedAt", now
        );
        return ResponseEntity.ok(ApiResponse.ok(stats));
    }

    // ─────────────────────────────────────────────────────
    // POST /api/v1/flights/ingest/trigger
    // ─────────────────────────────────────────────────────

    @PostMapping("/ingest/trigger")
    @Operation(summary = "Manually trigger a live OpenSky ingestion cycle")
    public ResponseEntity<ApiResponse<Map<String, Object>>> triggerIngestion() {
        int stored = openSkyService.ingestLiveFlights();
        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "stored", stored,
                "triggeredAt", Instant.now()
        )));
    }

    // ─────────────────────────────────────────────────────
    // GET /api/v1/flights?page=0&size=20
    // ─────────────────────────────────────────────────────

    @GetMapping
    @Operation(summary = "Paginated list of recent raw flight records")
    public ResponseEntity<ApiResponse<List<LiveFlightDto>>> listFlights(
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "20") int size) {

        Page<FlightRaw> pg = rawRepo.findAll(
                PageRequest.of(page, Math.min(size, 100),
                        Sort.by(Sort.Direction.DESC, "ingestedAt")));

        List<LiveFlightDto> dtos = pg.getContent().stream()
                .map(this::toDto).collect(Collectors.toList());

        return ResponseEntity.ok(ApiResponse.ok(dtos, (int) pg.getTotalElements()));
    }

    // ─────────────────────────────────────────────────────
    // Mapper
    // ─────────────────────────────────────────────────────

    private LiveFlightDto toDto(FlightRaw r) {
        return LiveFlightDto.builder()
                .icao24(r.getIcao24())
                .callsign(r.getCallsign())
                .originCountry(r.getOriginCountry())
                .latitude(r.getLatitude())
                .longitude(r.getLongitude())
                .altitude(r.getBaroAltitude())
                .velocity(r.getVelocity() != null ? r.getVelocity() * 3.6 : null) // m/s → km/h
                .heading(r.getTrueTrack())
                .verticalRate(r.getVerticalRate())
                .onGround(r.getOnGround())
                .capturedAt(r.getIngestedAt())
                .build();
    }
}
