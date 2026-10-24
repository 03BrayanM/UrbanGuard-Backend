package co.edu.unicauca.security_service.entity;

import java.time.LocalTime;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "patrol_route_schedules")
public class PatrolRouteSchedule {
    @Id public UUID id;
    @Column(name = "route_id", nullable = false) public UUID routeId;
    @Column(name = "complex_id", nullable = false) public UUID complexId;
    @Column(name = "schedule_time", nullable = false) public LocalTime scheduleTime;
    @Column(name = "days_of_week", nullable = false, length = 32) public String daysOfWeek;

    protected PatrolRouteSchedule() {}

    public PatrolRouteSchedule(UUID routeId, UUID complexId, LocalTime scheduleTime, String daysOfWeek) {
        this.id = UUID.randomUUID();
        this.routeId = routeId;
        this.complexId = complexId;
        this.scheduleTime = scheduleTime;
        this.daysOfWeek = daysOfWeek;
    }
}
