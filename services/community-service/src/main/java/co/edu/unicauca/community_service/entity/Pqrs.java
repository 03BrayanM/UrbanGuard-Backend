package co.edu.unicauca.community_service.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "pqrs")
public class Pqrs {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complex_id", nullable = false)
    private ResidentialComplex complex;

    @Column(name = "author_id", nullable = false)
    private UUID authorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private PqrsType type;

    @Column(nullable = false, length = 120)
    private String subject;

    @Column(nullable = false, length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private PqrsStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Pqrs() {}

    public Pqrs(UUID id, ResidentialComplex complex, UUID authorId, PqrsType type,
            String subject, String description, Instant createdAt) {
        this.id = java.util.Objects.requireNonNull(id);
        this.complex = java.util.Objects.requireNonNull(complex);
        this.authorId = java.util.Objects.requireNonNull(authorId);
        this.type = java.util.Objects.requireNonNull(type);
        this.subject = java.util.Objects.requireNonNull(subject);
        this.description = java.util.Objects.requireNonNull(description);
        this.status = PqrsStatus.SUBMITTED;
        this.createdAt = java.util.Objects.requireNonNull(createdAt);
    }

    public UUID getId() { return id; }
    public ResidentialComplex getComplex() { return complex; }
    public UUID getAuthorId() { return authorId; }
    public PqrsType getType() { return type; }
    public String getSubject() { return subject; }
    public String getDescription() { return description; }
    public PqrsStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
}
