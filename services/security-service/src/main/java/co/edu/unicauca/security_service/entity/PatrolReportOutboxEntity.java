package co.edu.unicauca.security_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "patrol_report_outbox")
public class PatrolReportOutboxEntity {
    @Id @Column(name = "event_id") public UUID eventId;
    @Column(name = "report_id", nullable = false) public UUID reportId;
    @Column(name = "routing_key", nullable = false, length = 120) public String routingKey;
    @Column(name = "payload_json", nullable = false, columnDefinition = "text") public String payloadJson;
    @Column(name = "created_at", nullable = false) public Instant createdAt;
    @Column(name = "published_at") public Instant publishedAt;
    @Column(name = "claim_token") public UUID claimToken;
    @Column(name = "claim_until") public Instant claimUntil;
    @Column(nullable = false) public int attempts;

    protected PatrolReportOutboxEntity() { }

    public PatrolReportOutboxEntity(UUID eventId, UUID reportId, String routingKey,
            String payloadJson, Instant createdAt) {
        this.eventId = eventId; this.reportId = reportId; this.routingKey = routingKey;
        this.payloadJson = payloadJson; this.createdAt = createdAt;
    }
}
