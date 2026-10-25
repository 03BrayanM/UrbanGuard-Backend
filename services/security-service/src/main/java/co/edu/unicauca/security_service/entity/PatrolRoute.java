package co.edu.unicauca.security_service.entity;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "patrol_routes")
public class PatrolRoute {
    @Id public UUID id;
    @Column(name = "complex_id", nullable = false) public UUID complexId;
    @Column(nullable = false, length = 120) public String name;
    @Column(length = 500) public String description;
    @Column(nullable = false) public boolean active;
    @Column(nullable = false) public boolean archived;
    @Column(name = "created_at", nullable = false) public Instant createdAt;
    @Column(name = "created_by", nullable = false) public UUID createdBy;

    protected PatrolRoute() {}

    public PatrolRoute(UUID complexId, String name, String description, UUID createdBy, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.complexId = complexId;
        this.name = name;
        this.description = description;
        this.active = true;
        this.createdAt = createdAt;
        this.createdBy = createdBy;
    }
}
