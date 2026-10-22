package co.edu.unicauca.security_service.entity;

import java.io.Serializable;
import java.util.UUID;

public class RouteCheckpointId implements Serializable {
    public UUID routeId;
    public Integer position;

    public RouteCheckpointId() {}

    public RouteCheckpointId(UUID routeId, Integer position) {
        this.routeId = routeId;
        this.position = position;
    }

    @Override public boolean equals(Object other) {
        return other instanceof RouteCheckpointId id
                && java.util.Objects.equals(routeId, id.routeId)
                && java.util.Objects.equals(position, id.position);
    }

    @Override public int hashCode() { return java.util.Objects.hash(routeId, position); }
}
