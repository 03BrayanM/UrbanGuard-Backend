package co.edu.unicauca.notification_service.exception;

import org.springframework.http.HttpStatus;

/**
 * Error de negocio del servicio con {@link HttpStatus} embebido;
 * el {@code GlobalExceptionHandler} lo convierte en un {@code ApiError} consistente.
 */
public class ApiException extends RuntimeException {

	private final HttpStatus status;

	public ApiException(HttpStatus status, String message) {
		super(message);
		this.status = status;
	}

	public ApiException(HttpStatus status, String message, Throwable cause) {
		super(message, cause);
		this.status = status;
	}

	public HttpStatus getStatus() {
		return status;
	}
}
