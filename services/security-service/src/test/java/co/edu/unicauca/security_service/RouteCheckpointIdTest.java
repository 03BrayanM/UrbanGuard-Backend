package co.edu.unicauca.security_service;

import co.edu.unicauca.security_service.entity.RouteCheckpointId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RouteCheckpointIdTest {
    @Test void compositeIdentityUsesRouteAndPosition() {
        UUID route = UUID.randomUUID();
        var id = new RouteCheckpointId(route, 1);
        var same = new RouteCheckpointId(route, 1);
        assertThat(id).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(id).isNotEqualTo(null).isNotEqualTo("route")
                .isNotEqualTo(new RouteCheckpointId(UUID.randomUUID(), 1))
                .isNotEqualTo(new RouteCheckpointId(route, 2));
        var empty = new RouteCheckpointId();
        assertThat(empty).isEqualTo(new RouteCheckpointId());
        assertThat(empty).isNotEqualTo(id);
    }
}
