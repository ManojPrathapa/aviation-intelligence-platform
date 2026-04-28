package com.aviation.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity
@Table(name = "ingestion_log")
@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class IngestionLog {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "api_source", length = 50)   private String apiSource;
    @Column(name = "records_fetched")           private Integer recordsFetched;
    @Column(name = "records_stored")            private Integer recordsStored;
    @Column(name = "records_rejected")          private Integer recordsRejected;
    @Column(name = "duration_ms")               private Long durationMs;
    @Column(name = "status", length = 20)       private String status;
    @Column(name = "error_message", columnDefinition = "text") private String errorMessage;
    @Column(name = "logged_at")                 private Instant loggedAt;
    @PrePersist void prePersist() { if (loggedAt == null) loggedAt = Instant.now(); }
}
