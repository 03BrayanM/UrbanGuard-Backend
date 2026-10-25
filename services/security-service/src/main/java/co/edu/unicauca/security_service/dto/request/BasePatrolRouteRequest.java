package co.edu.unicauca.security_service.dto.request;

import co.edu.unicauca.security_service.validation.StrictRequestValue;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public abstract class BasePatrolRouteRequest {
    @NotBlank @Size(max = 120)
    protected String name;
    @Size(max = 500)
    protected String description;
    @NotEmpty
    protected List<@NotNull UUID> checkpointIds;
    protected List<RouteScheduleRequest> schedules;
    protected Boolean active = Boolean.TRUE;

    public String getName() { return name; }
    public String getDescription() { return description; }
    public List<UUID> getCheckpointIds() { return checkpointIds; }
    public List<RouteScheduleRequest> getSchedules() { return schedules; }
    public Boolean getActive() { return active; }

    @JsonSetter("schedules")
    public void setSchedules(List<RouteScheduleRequest> value) { schedules = value; }

    @JsonSetter("name")
    public void setName(Object value) { name = text(value); }
    @JsonSetter("description")
    public void setDescription(Object value) { description = text(value); }
    @JsonSetter("checkpointIds")
    public void setCheckpointIds(List<UUID> value) { checkpointIds = value; }
    @JsonSetter("active")
    public void setActive(Boolean value) { active = value; }
    @JsonAnySetter
    public void unknown(String name, Object value) { throw StrictRequestValue.bad(); }

    protected static String text(Object value) {
        if (value == null) return null;
        if (value instanceof String string) return string;
        throw StrictRequestValue.bad();
    }
}
