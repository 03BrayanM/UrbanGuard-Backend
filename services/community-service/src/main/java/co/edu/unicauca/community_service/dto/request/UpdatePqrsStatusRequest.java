package co.edu.unicauca.community_service.dto.request;

import co.edu.unicauca.community_service.entity.PqrsStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo del cambio de estado de una PQRS por parte de un administrador.
 *
 * <p>La respuesta es obligatoria en todas las transiciones: es la trazabilidad
 * que verá el residente. Los destinos válidos los decide la máquina de estados;
 * enviar uno no permitido devuelve 409.
 */
public record UpdatePqrsStatusRequest(
        @NotNull PqrsStatus status,
        @NotBlank @Size(max = 2000) String response) {

    public UpdatePqrsStatusRequest {
        if (response != null) response = response.trim();
    }
}
