package co.edu.unicauca.identity_service.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo del {@code POST /api/users} — flujo de provisión (HU-039, lado receptor).
 * Resident Service lo invoca tras aprobar una {@code SolicitudVinculacion}.
 *
 * <p>Usuario puro: solo identidad (email) y datos personales. Este servicio no
 * persiste ni administra {@code rol}/{@code conjunto_id}; los claims en el JWT
 * los gestiona Auth0 por su cuenta.
 *
 * <p>{@code password} NO existe aquí a propósito: este servicio jamás almacena
 * contraseñas. La creación en Auth0 usa una contraseña temporal generada y
 * descartada (ver Auth0Client).
 */
public record CreateUserRequest(
        @NotBlank(message = "email es obligatorio")
        @Email(message = "email no tiene formato válido")
        String email,

        @NotBlank(message = "nombres es obligatorio")
        @Size(max = 100, message = "nombres no puede exceder 100 caracteres")
        String nombres,

        @NotBlank(message = "apellidos es obligatorio")
        @Size(max = 100, message = "apellidos no puede exceder 100 caracteres")
        String apellidos,

        @Size(max = 30, message = "telefono no puede exceder 30 caracteres")
        @Pattern(regexp = "^[+0-9()\\- ]*$", message = "telefono solo admite dígitos, +, (), - y espacios")
        String telefono) {
}