package co.edu.unicauca.community_service.dto.request;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record PackageRecipientAuthorizationRequest(
        @NotNull(message = "La unidad es obligatoria") UUID unitId,
        @NotNull(message = "El residente es obligatorio") UUID residentId) {}
