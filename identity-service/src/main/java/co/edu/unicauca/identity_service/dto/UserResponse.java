package co.edu.unicauca.identity_service.dto;

import java.time.Instant;

import co.edu.unicauca.identity_service.enums.Rol;

/**
 * Representación externa del usuario (API). Nunca se expone la entidad JPA.
 */
public record UserResponse(
        String userId,
        String email,
        Rol rol,
        Long conjuntoId,
        boolean activo,
        Instant createdAt,
        Instant updatedAt) {
}