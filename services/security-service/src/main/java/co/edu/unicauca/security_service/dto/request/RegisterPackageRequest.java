package co.edu.unicauca.security_service.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record RegisterPackageRequest(
        @NotNull UUID residentialUnitId,
        @NotNull UUID residentId,
        @Size(max = 50) String residentialUnitLabel,
        @NotBlank @Size(max = 150) String recipientName,
        @Size(max = 150) String sender,
        @Size(max = 500) String description,
        @Size(max = 500) String observations,
        @Size(max = 500) String evidenceUrl
) {}
