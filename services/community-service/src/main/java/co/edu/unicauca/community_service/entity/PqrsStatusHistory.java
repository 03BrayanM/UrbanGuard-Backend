package co.edu.unicauca.community_service.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Una transición de estado aplicada por un administrador.
 *
 * <p>Es el registro inmutable que da trazabilidad a la PQRS: conserva el estado
 * anterior, el nuevo, la respuesta que lo justificó y quién lo hizo. La PQRS
 * mantiene además una copia desnormalizada de la última respuesta para que el
 * listado no tenga que leer el historial completo.
 */
@Entity
@Table(name = "pqrs_status_history")
public class PqrsStatusHistory {
    @Id
    private UUID id;

    @Column(name = "pqrs_id", nullable = false)
    private UUID pqrsId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", nullable = false, length = 16)
    private PqrsStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 16)
    private PqrsStatus toStatus;

    @Column(nullable = false, length = 2000)
    private String response;

    @Column(name = "responded_by", nullable = false)
    private UUID respondedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PqrsStatusHistory() {}

    public PqrsStatusHistory(UUID id, UUID pqrsId, PqrsStatus fromStatus, PqrsStatus toStatus,
            String response, UUID respondedBy, Instant createdAt) {
        this.id = Objects.requireNonNull(id);
        this.pqrsId = Objects.requireNonNull(pqrsId);
        this.fromStatus = Objects.requireNonNull(fromStatus);
        this.toStatus = Objects.requireNonNull(toStatus);
        this.response = Objects.requireNonNull(response);
        this.respondedBy = Objects.requireNonNull(respondedBy);
        this.createdAt = Objects.requireNonNull(createdAt);
    }

    /** Construye la fila a partir de la transición que aplicó la entidad. */
    public static PqrsStatusHistory from(UUID pqrsId, Pqrs.Transition transition) {
        return new PqrsStatusHistory(UUID.randomUUID(), pqrsId, transition.from(),
                transition.to(), transition.response(), transition.respondedBy(), transition.at());
    }

    public UUID getId() { return id; }
    public UUID getPqrsId() { return pqrsId; }
    public PqrsStatus getFromStatus() { return fromStatus; }
    public PqrsStatus getToStatus() { return toStatus; }
    public String getResponse() { return response; }
    public UUID getRespondedBy() { return respondedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
