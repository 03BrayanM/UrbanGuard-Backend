package co.edu.unicauca.security_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "patrol_report_requests")
public class PatrolReportRequestEntity {
    @Id public UUID id;
    @Column(name = "complex_id", nullable = false) public UUID complexId;
    @Column(name = "guard_id", nullable = false) public UUID guardId;
    @Column(name = "idempotency_key", nullable = false, length = 120) public String idempotencyKey;
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "request_hash", nullable = false, length = 64) public String requestHash;
    @Column(name = "report_id", nullable = false) public UUID reportId;
    @Column(name = "public_id", nullable = false, length = 255) public String publicId;
    @Column(name = "reported_at", nullable = false) public Instant reportedAt;
    @Column(nullable = false, length = 24) public String status;
    @Column(name = "lease_token") public UUID leaseToken;
    @Column(name = "lease_until") public Instant leaseUntil;
    @Column(name = "asset_id", length = 255) public String assetId;
    @Column(name = "response_json", columnDefinition = "text") public String responseJson;
    @Column(name = "updated_at", nullable = false) public Instant updatedAt;
    @Column(name = "expires_at", nullable = false) public Instant expiresAt;

    protected PatrolReportRequestEntity() { }
}
