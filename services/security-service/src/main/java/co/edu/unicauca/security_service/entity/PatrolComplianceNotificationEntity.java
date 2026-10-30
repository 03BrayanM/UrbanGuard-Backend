package co.edu.unicauca.security_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "patrol_compliance_notifications")
public class PatrolComplianceNotificationEntity {
    @Id
    public UUID id;

    @Column(name = "complex_id", nullable = false)
    public UUID complexId;

    @Column(name = "occurrence_id", nullable = false)
    public UUID occurrenceId;

    @Column(name = "execution_id")
    public UUID executionId;

    @Column(nullable = false)
    public String type;

    @Column(name = "notified_at", nullable = false)
    public Instant notifiedAt;

    protected PatrolComplianceNotificationEntity() {
    }

    public PatrolComplianceNotificationEntity(UUID id, UUID complexId, UUID occurrenceId, UUID executionId,
            String type, Instant notifiedAt) {
        this.id = id;
        this.complexId = complexId;
        this.occurrenceId = occurrenceId;
        this.executionId = executionId;
        this.type = type;
        this.notifiedAt = notifiedAt;
    }
}
