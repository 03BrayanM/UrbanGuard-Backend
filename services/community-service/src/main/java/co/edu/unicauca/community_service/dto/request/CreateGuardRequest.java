package co.edu.unicauca.community_service.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateGuardRequest(
        @NotBlank(message = "email es obligatorio")
        @Email(message = "email no tiene formato válido")
        String email,

        @NotBlank(message = "nombres es obligatorio")
        @Size(max = 100, message = "nombres no puede exceder 100 caracteres")
        String nombres,

        @NotBlank(message = "apellidos es obligatorio")
        @Size(max = 100, message = "apellidos no puede exceder 100 caracteres")
        String apellidos,

        @NotBlank(message = "telefono es obligatorio")
        @Size(max = 30, message = "telefono no puede exceder 30 caracteres")
        @Pattern(regexp = "^[+0-9()\\- ]*$", message = "telefono solo admite dígitos, +, (), - y espacios")
        String telefono) {
}
