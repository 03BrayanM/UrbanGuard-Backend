package co.edu.unicauca.security_service.dto.request;

import co.edu.unicauca.security_service.validation.StrictRequestValue;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

public final class ReplaceCheckpointTagRequest {
    @NotBlank @Size(max = 64)
    private String uid;

    public String getUid() { return uid; }

    @JsonSetter("uid")
    public void setUid(JsonNode value) { uid = StrictRequestValue.text(value); }

    @JsonAnySetter
    public void unknown(String name, JsonNode value) { throw StrictRequestValue.bad(); }
}
