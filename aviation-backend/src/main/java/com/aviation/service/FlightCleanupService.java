package com.aviation.service;

import com.aviation.repository.FlightRawRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Cleanup service for old raw flight data.
 * Separated to avoid circular dependency with OpenSkyIngestionService.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlightCleanupService {

    private final FlightRawRepository rawRepo;

    @Transactional
    public int deleteOlderThan(Instant cutoff) {
        int deleted = rawRepo.deleteOlderThan(cutoff);
        log.info("[Cleanup] Deleted {} raw records before {}", deleted, cutoff);
        return deleted;
    }
}
