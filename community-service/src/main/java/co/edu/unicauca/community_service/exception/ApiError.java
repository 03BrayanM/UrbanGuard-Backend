package co.edu.unicauca.community_service.exception;

import java.time.Instant;

import org.slf4j.MDC;
import org.springframework.http.HttpStatus;

public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path,
        String correlationId) {

    public static ApiError of(HttpStatus status, String message, String path) {
        return new ApiError(Instant.now(), status.value(), status.getReasonPhrase(),
                message, path, MDC.get("correlationId"));
    }
}
