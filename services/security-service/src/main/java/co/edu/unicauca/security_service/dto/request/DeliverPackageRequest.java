package co.edu.unicauca.security_service.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeliverPackageRequest(
        @NotBlank @Size(max = 150) String deliveredTo,
        @Size(max = 500) String observations
) {}
