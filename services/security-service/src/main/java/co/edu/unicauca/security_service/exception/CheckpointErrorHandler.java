package co.edu.unicauca.security_service.exception;

import java.util.Map;
import java.util.LinkedHashMap;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class CheckpointErrorHandler {
    @ExceptionHandler(PatrolApiException.class)
    ResponseEntity<Map<String, Object>> patrol(PatrolApiException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", ex.code());
        body.put("message", ex.getMessage());
        if (ex.details() != null) body.put("details", ex.details());
        return ResponseEntity.status(ex.status()).body(body);
    }
    @ExceptionHandler(CheckpointApiException.class)
    ResponseEntity<Map<String, String>> api(CheckpointApiException ex) {
        return ResponseEntity.status(ex.status()).body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, String>> integrity(DataIntegrityViolationException ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message != null && message.contains("ux_patrol_route_complex_normalized_name"))
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Nombre de recorrido ya registrado"));
            if (message != null && (message.contains("ux_tag_active_uid") || message.contains("ux_tag_active_checkpoint")))
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "UID ya asignado"));
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("message", "Error interno"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<Map<String, String>> argument() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("message", "Parámetro inválido"));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class})
    ResponseEntity<Map<String, String>> body() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("message", "Cuerpo inválido"));
    }
}
