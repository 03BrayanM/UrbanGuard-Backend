package co.edu.unicauca.identity_service.dto;

import co.edu.unicauca.identity_service.enums.Rol;
import jakarta.validation.constraints.NotNull;

/**
 * Cuerpo de {@code PUT} / {@code PATCH /api/users/{userId}} (HU-005).
 *
 * <p><strong>PUT = fija un estado destino (idempotente):</strong> {@code rol} y
 * {@code conjuntoId} son obligatorios y el servicio escribe exactamente ese
 * estado; reintentar la misma petición no acumula cambios — clave del diseño
 * de consistencia §19.2 (Auth0 primero, base después).
 *
 * <p><strong>PATCH = parcial:</strong> solo se aplican los campos presentes.
 * La obligatoriedad se valida en el servicio (distinguir PUT de PATCH).
 *
 * <p>No se soporta cambiar {@code email} ni {@code activo} aquí: modificar el
 * email en Auth0 (DB connection) exige manejo especial no necesario en el MVP,
 * y la desactivación es HU-006 vía {@code DELETE}.
 */
public record UpdateUserRequest(
        @NotNull(message = "rol es obligatorio") Rol rol,
        @NotNull(message = "conjuntoId es obligatorio") Long conjuntoId) {
}