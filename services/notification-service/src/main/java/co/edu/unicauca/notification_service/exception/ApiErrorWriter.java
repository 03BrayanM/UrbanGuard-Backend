package co.edu.unicauca.notification_service.exception;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Escribe {@link ApiError} en las respuestas que genera la cadena de seguridad
 * (token ausente, inválido o acceso denegado), donde {@code @RestControllerAdvice}
 * todavía no interviene. Mantiene el mismo contrato JSON que el resto de errores
 * del servicio, incluido el {@code correlationId} del {@link MDC}.
 */
@Component
public class ApiErrorWriter {

	private final ObjectMapper objectMapper;

	public ApiErrorWriter(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public void write(HttpServletRequest request, HttpServletResponse response,
			HttpStatus status, String message) throws IOException {
		response.setStatus(status.value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		ApiError error = ApiError.of(status, message, request.getRequestURI(), MDC.get("correlationId"));
		objectMapper.writeValue(response.getOutputStream(), error);
	}
}
