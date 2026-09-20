package co.edu.unicauca.identity_service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Contrato S2S para sincronizar el rol de una cuenta con Auth0. */
public record RolePromotionRequest(
        @NotBlank(message = "rol es obligatorio")
        @Pattern(regexp = "RESIDENT|GUARD|ADMIN", message = "rol debe ser RESIDENT, GUARD o ADMIN")
        String rol) {
}
