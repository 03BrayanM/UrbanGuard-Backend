package co.edu.unicauca.security_service.dto.request;

import co.edu.unicauca.security_service.validation.StrictRequestValue;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class CreatePatrolBatchRequest {
    @NotNull private LocalDate weekStartDate;
    private List<@NotNull @Valid Entry> occurrences = List.of();
    private List<@NotNull UUID> routeIds = List.of();
    public LocalDate getWeekStartDate() { return weekStartDate; }
    public void setWeekStartDate(LocalDate value) { weekStartDate = value; }
    public List<Entry> getOccurrences() { return occurrences; }
    public void setOccurrences(List<Entry> value) { occurrences = value; }
    public List<UUID> getRouteIds() { return routeIds; }
    public void setRouteIds(List<UUID> value) { routeIds = value; }
    @JsonAnySetter public void unknown(String name, Object value) { throw StrictRequestValue.bad(); }

    public static final class Entry {
        @NotNull private UUID routeId;
        @NotNull private String scheduledAt;
        public UUID getRouteId() { return routeId; }
        public void setRouteId(UUID value) { routeId = value; }
        public String getScheduledAt() { return scheduledAt; }
        public void setScheduledAt(String value) { scheduledAt = value; }
        @JsonAnySetter public void unknown(String name, Object value) { throw StrictRequestValue.bad(); }
    }
}
