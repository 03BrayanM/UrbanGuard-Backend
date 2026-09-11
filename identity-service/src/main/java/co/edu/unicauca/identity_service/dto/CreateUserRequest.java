package co.edu.unicauca.identity_service.dto;

import co.edu.unicauca.identity_service.enums.Rol;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Cuerpo del {@code POST /api/users} — flujo de provisión (HU-039, lado receptor).
 * Resident Service lo invoca tras aprobar una {@code SolicitudVinculacion}.
 *
 * <p>{@code password} NO existe aquí a propósito: User Service jamás almacena
 * contraseñas. La creación en Auth0 usa una contraseña temporal generada y
 * descartada (ver Auth0Client).
 */
public record CreateUserRequest(
        @NotBlank(message = "email es obligatorio")
        @Email(message = "email no tiene formato válido")
        String email,

        @NotNull(message = "rol es obligatorio")
        Rol rol,

        @NotNull(message = "conjuntoId es obligatorio")
        Long conjuntoId) {
}