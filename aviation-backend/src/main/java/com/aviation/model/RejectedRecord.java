package com.aviation.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.Map;

@Entity
@Table(name = "rejected_records")
@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class RejectedRecord {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "source", length = 50) private String source;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_data", columnDefinition = "jsonb") private Map<String, Object> rawData;

    @Column(name = "rejection_reason", length = 500) private String rejectionReason;
    @Column(name = "rejected_at") private Instant rejectedAt;

    @PrePersist void prePersist() { if (rejectedAt == null) rejectedAt = Instant.now(); }
}
