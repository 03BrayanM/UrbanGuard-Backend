package co.edu.unicauca.community_service.dto.request;

import co.edu.unicauca.community_service.entity.PqrsType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreatePqrsRequest(
        @NotNull PqrsType type,
        @NotBlank @Size(max = 120) String subject,
        @NotBlank @Size(max = 2000) String description) {
    public CreatePqrsRequest {
        if (subject != null) subject = subject.trim();
        if (description != null) description = description.trim();
    }
}
