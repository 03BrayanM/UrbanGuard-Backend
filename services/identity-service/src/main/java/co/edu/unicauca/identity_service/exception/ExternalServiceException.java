package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

/**
 * Error de un recurso externo tras una mutación ya aplicada en Auth0.
 * <p>En el flujo §19.2 (Auth0 primero, DB después), si la escritura local falla
 * tras haber actualizado Auth0, se responde 502 con la instrucción de reintentar:
 * el endpoint es idempotente, así que el retry es un no-op en Auth0 y normalmente
 * completa la escritura en la DB (la mayoría de estas fallas son transitorias).
 */
public class ExternalServiceException extends ApiException {

    public ExternalServiceException(HttpStatus status, String message) {
        super(status, message);
    }

    public ExternalServiceException(HttpStatus status, String message, Throwable cause) {
        super(status, message, cause);
    }
}