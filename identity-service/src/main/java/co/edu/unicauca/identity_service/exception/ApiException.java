package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

/**
 * Base de errores de negocio del servicio. Cada subclase define un {@link HttpStatus};
 * el {@code GlobalExceptionHandler} lo convierte en un {@code ApiError} consistente.
 */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;

    protected ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    protected ApiException(HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}