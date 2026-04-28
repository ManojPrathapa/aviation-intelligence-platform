package com.aviation.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Lightweight service to write ingestion audit logs directly via JDBC
 * (avoids JPA overhead in high-frequency logging paths).
 */
@Slf4j
@Service
public class IngestionLogService {

    private final JdbcTemplate jdbc;

    public IngestionLogService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void logSuccess(String source, int fetched, int stored, int rejected, long durationMs) {
        try {
            jdbc.update("""
                INSERT INTO ingestion_log
                  (api_source, records_fetched, records_stored, records_rejected, duration_ms, status, logged_at)
                VALUES (?,?,?,?,?,'SUCCESS', NOW())
                """, source, fetched, stored, rejected, durationMs);
        } catch (Exception e) {
            log.warn("Failed to write ingestion log: {}", e.getMessage());
        }
    }

    public void logError(String source, String errorMessage) {
        try {
            jdbc.update("""
                INSERT INTO ingestion_log
                  (api_source, records_fetched, records_stored, records_rejected, duration_ms, status, error_message, logged_at)
                VALUES (?,0,0,0,0,'ERROR',?, NOW())
                """, source, errorMessage);
        } catch (Exception e) {
            log.warn("Failed to write error ingestion log: {}", e.getMessage());
        }
    }
}
