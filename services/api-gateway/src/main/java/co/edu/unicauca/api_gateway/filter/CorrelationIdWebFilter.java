package co.edu.unicauca.api_gateway.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * WebFilter que garantiza un Correlation ID en TODAS las peticiones.
 *
 * Se usa WebFilter (no GlobalFilter) para que el header también se propague
 * cuando una petición NO coincide con ninguna ruta (errores 404).
 *
 * 1. Si el cliente envía un X-Correlation-ID con formato válido (letras,
 *    números y guion, máximo 64), se respeta y propaga.
 * 2. Si no lo envía, o no cumple el formato, el Gateway genera un UUID.
 * 3. El header se propaga hacia los microservicios downstream.
 * 4. El mismo header se devuelve en la respuesta al cliente.
 */
@Component
public class CorrelationIdWebFilter implements WebFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(CorrelationIdWebFilter.class);
    private static final String CORRELATION_ID_HEADER = "X-Correlation-ID";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();

        String correlationId = request.getHeaders().getFirst(CORRELATION_ID_HEADER);
        if (!LogSanitizer.isValidCorrelationId(correlationId)) {
            correlationId = UUID.randomUUID().toString();
            log.debug("Generado nuevo Correlation ID: {}", correlationId);
        }

        ServerHttpRequest mutatedRequest = request.mutate()
                .header(CORRELATION_ID_HEADER, correlationId)
                .build();

        exchange.getResponse().getHeaders().add(CORRELATION_ID_HEADER, correlationId);

        return chain.filter(exchange.mutate().request(mutatedRequest).build());
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}