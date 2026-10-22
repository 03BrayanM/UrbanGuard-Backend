package co.edu.unicauca.security_service.dto.request;

import co.edu.unicauca.security_service.validation.StrictRequestValue;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;

public final class CreateCheckpointScanRequest {
    @NotBlank private String uid;
    public String getUid() { return uid; }
    public void setUid(Object value) {
        if (value != null && !(value instanceof String)) throw StrictRequestValue.bad();
        uid = (String) value;
    }
    @JsonAnySetter public void unknown(String name, Object value) { throw StrictRequestValue.bad(); }
}
