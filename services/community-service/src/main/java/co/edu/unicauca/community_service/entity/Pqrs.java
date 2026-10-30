package co.edu.unicauca.community_service.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import co.edu.unicauca.community_service.exception.PqrsTransitionException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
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

    // Campos aditivos de la gestión administrativa. Son opcionales para que la
    // creación siga insertando exactamente lo mismo que antes.

    @Column(name = "admin_response", length = 2000)
    private String adminResponse;

    @Column(name = "responded_by")
    private UUID respondedBy;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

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

    /**
     * Completa la marca de última modificación sin tocar el constructor ni el
     * contrato de creación: una PQRS recién creada se considera actualizada al
     * momento de su creación.
     */
    @PrePersist
    void touchUpdatedAt() {
        if (updatedAt == null) {
            updatedAt = createdAt;
        }
    }

    /**
     * Punto de entrada del patrón State. Valida la transición, escribe los
     * campos comunes y devuelve el registro que la capa de servicio persiste en
     * el historial.
     *
     * @throws PqrsTransitionException si el destino no es alcanzable.
     */
    public Transition transitionTo(PqrsStatus target, String response, UUID respondedBy, Instant at) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(respondedBy, "respondedBy");
        Objects.requireNonNull(at, "at");
        String normalized = response == null ? null : response.trim();
        if (normalized == null || normalized.isEmpty()) {
            throw new IllegalArgumentException("La respuesta administrativa es obligatoria");
        }
        if (normalized.length() > 2000) {
            throw new IllegalArgumentException("La respuesta administrativa supera 2000 caracteres");
        }

        PqrsState current = PqrsState.of(status);
        if (!current.canTransitionTo(target)) {
            throw new PqrsTransitionException(status, target);
        }

        PqrsStatus from = status;
        this.status = target;
        this.adminResponse = normalized;
        this.respondedBy = respondedBy;
        this.respondedAt = at;
        this.updatedAt = at;
        PqrsState.of(target).onEnter(this, at);
        return new Transition(from, target, normalized, respondedBy, at);
    }

    /** Efecto del estado RESOLVED; solo la máquina de estados lo invoca. */
    void markResolved(Instant at) {
        this.resolvedAt = Objects.requireNonNull(at);
    }

    public UUID getId() { return id; }
    public ResidentialComplex getComplex() { return complex; }
    public UUID getAuthorId() { return authorId; }
    public PqrsType getType() { return type; }
    public String getSubject() { return subject; }
    public String getDescription() { return description; }
    public PqrsStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public String getAdminResponse() { return adminResponse; }
    public UUID getRespondedBy() { return respondedBy; }
    public Instant getRespondedAt() { return respondedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getResolvedAt() { return resolvedAt; }

    /** Datos de una transición aplicada, listos para el historial. */
    public record Transition(PqrsStatus from, PqrsStatus to, String response,
            UUID respondedBy, Instant at) {
    }
}
