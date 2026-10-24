package co.edu.unicauca.security_service.dto.request;

import com.fasterxml.jackson.annotation.JsonSetter;

public final class UpdatePatrolRouteRequest extends BasePatrolRouteRequest {
    private Boolean active;

    public Boolean getActive() { return active; }

    @JsonSetter("active")
    public void setActive(Boolean value) { active = value; }
}
