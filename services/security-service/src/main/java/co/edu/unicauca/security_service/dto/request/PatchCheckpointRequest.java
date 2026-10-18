package co.edu.unicauca.security_service.dto.request;

import co.edu.unicauca.security_service.validation.StrictRequestValue;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

@JsonAutoDetect(getterVisibility = JsonAutoDetect.Visibility.NONE,
        isGetterVisibility = JsonAutoDetect.Visibility.NONE, fieldVisibility = JsonAutoDetect.Visibility.NONE)
public final class PatchCheckpointRequest {
    @Size(max = 120)
    private String name;
    @Size(max = 500)
    private String description;
    @Size(max = 200)
    private String location;
    private Boolean active;
    private boolean hasName;
    private boolean hasDescription;
    private boolean hasLocation;
    private boolean hasActive;

    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getLocation() { return location; }
    public Boolean getActive() { return active; }
    public boolean hasName() { return hasName; }
    public boolean hasDescription() { return hasDescription; }
    public boolean hasLocation() { return hasLocation; }
    public boolean hasActive() { return hasActive; }

    @JsonSetter("name")
    public void setName(JsonNode value) { hasName = true; name = StrictRequestValue.text(value); }
    @JsonSetter("description")
    public void setDescription(JsonNode value) { hasDescription = true; description = StrictRequestValue.text(value); }
    @JsonSetter("location")
    public void setLocation(JsonNode value) { hasLocation = true; location = StrictRequestValue.text(value); }
    @JsonSetter("active")
    public void setActive(JsonNode value) { hasActive = true; active = StrictRequestValue.bool(value); }

    @JsonAnySetter
    public void unknown(String name, JsonNode value) { throw StrictRequestValue.bad(); }

    @AssertTrue
    public boolean isNonEmpty() { return hasName || hasDescription || hasLocation || hasActive; }

    @AssertTrue
    public boolean isNameValid() { return !hasName || (name != null && !name.isBlank()); }
}
