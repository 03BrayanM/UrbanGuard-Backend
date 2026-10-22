package co.edu.unicauca.security_service.entity;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

@Entity
@Table(name = "route_checkpoints")
@IdClass(RouteCheckpointId.class)
public class RouteCheckpoint {
    @Id @Column(name = "route_id") public UUID routeId;
    @Id @Column(name = "position") public Integer position;
    @Column(name = "checkpoint_id", nullable = false) public UUID checkpointId;
    @Column(name = "complex_id", nullable = false) public UUID complexId;

    protected RouteCheckpoint() {}

    public RouteCheckpoint(UUID routeId, UUID checkpointId, UUID complexId, int position) {
        this.routeId = routeId;
        this.checkpointId = checkpointId;
        this.complexId = complexId;
        this.position = position;
    }
}
