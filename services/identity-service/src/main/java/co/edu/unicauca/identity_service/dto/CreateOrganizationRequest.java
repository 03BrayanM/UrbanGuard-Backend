package co.edu.unicauca.identity_service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Petición interna para crear la Auth0 Organization de un conjunto. El {@code name}
 * es el slug (convención {@code c_<uuid>}, único e inmutable en el tenant) y el
 * {@code displayName} el nombre humano del conjunto. El miembro creador SIEMPRE
 * sale del {@code sub} del JWT portador; nunca se recibe un userId del cliente.
 */
public record CreateOrganizationRequest(
        @NotBlank
        @Pattern(regexp = "^[a-z0-9_-]{3,64}$", message = "slug no válido")
        @Size(max = 64)
        String name,

        @NotBlank
        @Size(max = 150)
        String displayName) {
}