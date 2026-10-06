package co.edu.unicauca.api_gateway.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

/**
 * Endpoints de fallback para el Circuit Breaker.
 *
 * Cuando un microservicio downstream está degradado (circuito abierto),
 * las peticiones se redirigen aquí vía `fallbackUri: forward:/fallback/xxx`
 * y se devuelve una respuesta 503 consistente sin exponer stack traces.
 */
@RestController
@RequestMapping("/fallback")
public class FallbackController {

    @RequestMapping(value = "/identity", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<Map<String, Object>> identityFallback() {
        return buildServiceUnavailable("El servicio de identidad no está disponible temporalmente.");
    }

    @RequestMapping(value = "/community", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<Map<String, Object>> communityFallback() {
        return buildServiceUnavailable("El servicio de comunidad no está disponible temporalmente.");
    }

    private ResponseEntity<Map<String, Object>> buildServiceUnavailable(String message) {
        Map<String, Object> body = Map.of(
                "timestamp", Instant.now().toString(),
                "status", HttpStatus.SERVICE_UNAVAILABLE.value(),
                "error", "Service Unavailable",
                "message", message
        );
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }
}
