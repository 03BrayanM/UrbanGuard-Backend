package co.edu.unicauca.identity_service.exception;

import java.time.Instant;

import org.springframework.http.HttpStatus;

/**
 * Estructura uniforme de error de la API (sección 25).
 * Incluye correlationId si el gateway lo propagó (o el generado localmente).
 */
public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path,
        String correlationId) {

    public static ApiError of(HttpStatus status, String message, String path, String correlationId) {
        return new ApiError(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                message,
                path,
                correlationId);
    }
}