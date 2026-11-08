package co.edu.unicauca.community_service.dto.request;

import co.edu.unicauca.community_service.entity.ResidentType;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateOwnerTenantRequest(
        @NotNull(message = "type es obligatorio")
        ResidentType type,

        @NotBlank(message = "nombres es obligatorio")
        @Size(max = 100, message = "nombres no puede exceder 100 caracteres")
        String nombres,

        @NotBlank(message = "apellidos es obligatorio")
        @Size(max = 100, message = "apellidos no puede exceder 100 caracteres")
        String apellidos,

        @NotBlank(message = "documento es obligatorio")
        @Size(max = 30, message = "documento no puede exceder 30 caracteres")
        @Pattern(regexp = "^[A-Za-z0-9-]+$",
                message = "documento solo admite letras, números y guion")
        String documento,

        @NotBlank(message = "email es obligatorio")
        @Email(message = "email no tiene formato válido")
        @Size(max = 254, message = "email no puede exceder 254 caracteres")
        String email,

        @NotBlank(message = "telefono es obligatorio")
        @Size(max = 30, message = "telefono no puede exceder 30 caracteres")
        @Pattern(regexp = "^[+0-9()\\- ]*$",
                message = "telefono solo admite dígitos, +, (), - y espacios")
        String telefono) {

    public CreateOwnerTenantRequest {
        nombres = trim(nombres);
        apellidos = trim(apellidos);
        documento = trim(documento);
        email = trim(email);
        telefono = trim(telefono);
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}
