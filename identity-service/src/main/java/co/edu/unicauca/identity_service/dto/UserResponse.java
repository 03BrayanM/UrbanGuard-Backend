package co.edu.unicauca.identity_service.dto;

import java.time.Instant;

/**
 * Representación externa del usuario (API). Nunca se expone la entidad JPA.
 * <p>Usuario puro: sin rol ni conjunto_id (esos viven en el token, no aquí).
 */
public record UserResponse(
        String userId,
        String email,
        String nombres,
        String apellidos,
        String telefono,
        boolean activo,
        Instant createdAt,
        Instant updatedAt) {
}