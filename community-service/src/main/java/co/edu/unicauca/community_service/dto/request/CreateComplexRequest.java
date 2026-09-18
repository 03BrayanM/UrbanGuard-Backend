package co.edu.unicauca.community_service.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateComplexRequest(
        @NotBlank String activationCode,
        @NotBlank @Size(max = 150) String name,
        @NotBlank @Size(max = 255) String address,
        @NotBlank @Size(max = 120) String city,
        @NotNull @Positive Integer numberOfUnits) {
}
