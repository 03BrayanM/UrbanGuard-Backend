package co.edu.unicauca.security_service.dto.request;

import co.edu.unicauca.security_service.validation.StrictRequestValue;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

public final class CreateCheckpointRequest {
    @NotBlank @Size(max = 120)
    private String name;
    @Size(max = 500)
    private String description;
    @Size(max = 200)
    private String location;
    @NotBlank @Size(max = 64)
    private String uid;

    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getLocation() { return location; }
    public String getUid() { return uid; }

    @JsonSetter("name")
    public void setName(JsonNode value) { name = StrictRequestValue.text(value); }
    @JsonSetter("description")
    public void setDescription(JsonNode value) { description = StrictRequestValue.text(value); }
    @JsonSetter("location")
    public void setLocation(JsonNode value) { location = StrictRequestValue.text(value); }
    @JsonSetter("uid")
    public void setUid(JsonNode value) { uid = StrictRequestValue.text(value); }

    @JsonAnySetter
    public void unknown(String name, JsonNode value) { throw StrictRequestValue.bad(); }
}
