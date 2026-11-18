package co.edu.unicauca.community_service.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "community_event_outbox")
public class CommunityEventOutboxEntity {
    @Id
    @Column(name = "event_id")
    public UUID eventId;
    @Column(name = "routing_key", nullable = false, length = 120)
    public String routingKey;
    @Column(name = "payload_json", nullable = false, columnDefinition = "text")
    public String payloadJson;
    @Column(name = "created_at", nullable = false)
    public Instant createdAt;
    @Column(name = "published_at")
    public Instant publishedAt;
    @Column(name = "claim_token")
    public UUID claimToken;
    @Column(name = "claim_until")
    public Instant claimUntil;
    @Column(nullable = false)
    public int attempts;

    protected CommunityEventOutboxEntity() {
    }

    public CommunityEventOutboxEntity(UUID eventId, String routingKey, String payloadJson, Instant createdAt) {
        this.eventId = eventId;
        this.routingKey = routingKey;
        this.payloadJson = payloadJson;
        this.createdAt = createdAt;
        this.attempts = 0;
    }
}
