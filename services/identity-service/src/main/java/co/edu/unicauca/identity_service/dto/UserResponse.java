package co.edu.unicauca.identity_service.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Representación externa del usuario (API). Nunca se expone la entidad JPA.
 * <p>Usuario puro: sin rol ni conjunto_id (esos viven en el token, no aquí).
 * <p>{@code created} solo se rellena en {@code POST /api/users/staff}: indica si la
 * cuenta se acaba de provisionar (true) o ya existía (false). En el resto de
 * endpoints queda {@code null} y Jackson no lo serializa.
 */
public record UserResponse(
        UUID publicId,
        String userId,
        String email,
        String nombres,
        String apellidos,
        String telefono,
        boolean activo,
        Instant createdAt,
        Instant updatedAt,
        Boolean created) {
}