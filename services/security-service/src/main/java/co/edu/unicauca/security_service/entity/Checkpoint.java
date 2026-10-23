package co.edu.unicauca.security_service.entity;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "checkpoints")
public class Checkpoint {
    
    @Id public UUID id;
    @Column(name = "complex_id", nullable = false) 
    public UUID complexId;

    @Column(nullable = false, length = 120) 
    public String name;

    @Column(length = 500) 
    public String description;

    @Column(length = 200) 
    public String location;

    @Column(nullable = false) 
    public boolean active;

    @Column(name = "created_at", nullable = false) 
    public Instant createdAt;

    @Column(name = "created_by", nullable = false) 
    public UUID createdBy;

    @Column(name = "updated_at", nullable = false) 
    public Instant updatedAt;

    protected Checkpoint() {}

    public Checkpoint(UUID complexId, String name, String description, String location, UUID actor, Instant now) {
        this.id = UUID.randomUUID();
        this.complexId = complexId;
        this.name = name;
        this.description = description;
        this.location = location;
        this.active = true;
        this.createdAt = now;
        this.createdBy = actor;
        this.updatedAt = now;
    }
}
