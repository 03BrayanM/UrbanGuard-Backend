package co.edu.unicauca.security_service.entity;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "checkpoint_tag_assignments")
public class CheckpointTagAssignment {

    @Id public UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "checkpoint_id", nullable = false) 
    public Checkpoint checkpoint;

    @Column(name = "normalized_uid", nullable = false, length = 64) 
    public String normalizedUid;

    @Column(name = "assigned_at", nullable = false) 
    public Instant assignedAt;
    
    @Column(name = "assigned_by", nullable = false) 
    public UUID assignedBy;

    @Column(name = "unassigned_at") 
    public Instant unassignedAt;

    @Column(name = "unassigned_by") 
    public UUID unassignedBy;

    protected CheckpointTagAssignment() {}

    public CheckpointTagAssignment(Checkpoint checkpoint, String uid, UUID actor, Instant now) {
        this.id = UUID.randomUUID();
        this.checkpoint = checkpoint;
        this.normalizedUid = uid;
        this.assignedAt = now;
        this.assignedBy = actor;
    }

    public void close(UUID actor, Instant now) {
        this.unassignedAt = now;
        this.unassignedBy = actor;
    }
}
