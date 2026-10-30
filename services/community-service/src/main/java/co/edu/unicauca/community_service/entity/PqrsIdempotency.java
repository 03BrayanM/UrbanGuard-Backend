package co.edu.unicauca.community_service.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "pqrs_idempotency", uniqueConstraints = @UniqueConstraint(
        name = "uq_pqrs_idempotency_scope", columnNames = {"complex_id", "author_id", "idempotency_key"}))
public class PqrsIdempotency {
    @Id
    private UUID id;

    @Column(name = "complex_id", nullable = false)
    private UUID complexId;

    @Column(name = "author_id", nullable = false)
    private UUID authorId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(nullable = false, length = 64)
    private String fingerprint;

    @Column(name = "pqrs_id", nullable = false)
    private UUID pqrsId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected PqrsIdempotency() {}

    public PqrsIdempotency(UUID complexId, UUID authorId, String idempotencyKey,
            String fingerprint, UUID pqrsId, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.complexId = Objects.requireNonNull(complexId);
        this.authorId = Objects.requireNonNull(authorId);
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey);
        this.fingerprint = Objects.requireNonNull(fingerprint);
        this.pqrsId = Objects.requireNonNull(pqrsId);
        this.createdAt = Objects.requireNonNull(createdAt);
        this.expiresAt = createdAt.plus(java.time.Duration.ofDays(7));
    }

    public UUID getId() { return id; }
    public UUID getComplexId() { return complexId; }
    public UUID getAuthorId() { return authorId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getFingerprint() { return fingerprint; }
    public UUID getPqrsId() { return pqrsId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
}
