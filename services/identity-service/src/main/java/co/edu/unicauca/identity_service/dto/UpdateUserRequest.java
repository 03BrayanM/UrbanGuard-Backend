package co.edu.unicauca.identity_service.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo del {@code PUT /api/users/me} — actualización parcial del perfil propio.
 * Todos los campos son opcionales: solo se actualizan los que lleguen en el body.
 *
 * <p>{@code email}, {@code userId}, {@code activo} y timestamps nunca se modifican
 * desde este endpoint (el usuario no los controla).
 */
public record UpdateUserRequest(
        @Size(max = 100, message = "nombres no puede exceder 100 caracteres")
        String nombres,

        @Size(max = 100, message = "apellidos no puede exceder 100 caracteres")
        String apellidos,

        @Size(max = 30, message = "telefono no puede exceder 30 caracteres")
        @Pattern(regexp = "^[+0-9()\\- ]*$", message = "telefono solo admite dígitos, +, (), - y espacios")
        String telefono) {
}
