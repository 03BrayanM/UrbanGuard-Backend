package co.edu.unicauca.api_gateway.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * WebFilter de logging para TODAS las peticiones.
 *
 * Registra método HTTP, path, status y latencia.
 * No registra cuerpos, tokens ni cabeceras sensibles.
 *
 * Se usa WebFilter para capturar también erratas de enrutamiento (404).
 */
@Component
public class RequestLoggingWebFilter implements WebFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingWebFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        long startTime = System.currentTimeMillis();

        HttpMethod method = request.getMethod();
        String path = LogSanitizer.sanitize(request.getPath().value());
        String clientIp = request.getRemoteAddress() != null
                ? request.getRemoteAddress().getAddress().getHostAddress()
                : "unknown";
        String correlationId = LogSanitizer.sanitize(request.getHeaders().getFirst("X-Correlation-ID"));

        log.info("[{}] REQUEST  {} {} from {}", correlationId, method, path, clientIp);

        return chain.filter(exchange).then(Mono.fromRunnable(() -> {
            long duration = System.currentTimeMillis() - startTime;
            ServerHttpResponse response = exchange.getResponse();
            int statusCode = response.getStatusCode() != null
                    ? response.getStatusCode().value()
                    : 0;

            log.info("[{}] RESPONSE {} {} -> {} ({} ms)",
                    correlationId, method, path, statusCode, duration);
        }));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }
}