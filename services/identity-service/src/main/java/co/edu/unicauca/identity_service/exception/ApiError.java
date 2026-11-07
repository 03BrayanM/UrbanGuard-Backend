package co.edu.unicauca.identity_service.exception;

import java.time.Instant;

import org.springframework.http.HttpStatus;

/**
 * Estructura uniforme de error de la API (sección 25).
 * Incluye correlationId si el gateway lo propagó (o el generado localmente).
 *
 * <p>{@code code} es un identificador de negocio opcional (p. ej.
 * {@code ACCOUNT_DISABLED}) para que el cliente distinga errores con el mismo
 * HTTP status; {@code null} cuando el error no lo necesita (contrato aditivo:
 * los consumidores no interpretan el campo nulo como cambio de formato).
 */
public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path,
        String correlationId,
        String code) {

    public static ApiError of(HttpStatus status, String message, String path, String correlationId) {
        return of(status, message, path, correlationId, null);
    }

    public static ApiError of(
            HttpStatus status, String message, String path, String correlationId, String code) {
        return new ApiError(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                message,
                path,
                correlationId,
                code);
    }
}
