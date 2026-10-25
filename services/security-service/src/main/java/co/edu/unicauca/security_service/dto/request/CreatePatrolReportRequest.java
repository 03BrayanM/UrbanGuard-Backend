package co.edu.unicauca.security_service.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record CreatePatrolReportRequest(@NotBlank @Size(max = 1000) String description,
        @Pattern(regexp = "SECURITY|INFRASTRUCTURE|LIGHTING|CLEANING|OTHER") String category,
        UUID executionId, UUID checkpointId) {
    public CreatePatrolReportRequest(String description, UUID executionId, UUID checkpointId) {
        this(description, "OTHER", executionId, checkpointId);
    }

    @JsonAnySetter
    public void unknown(String name, tools.jackson.databind.JsonNode value) {
        throw new IllegalArgumentException("Propiedad no permitida");
    }
}
