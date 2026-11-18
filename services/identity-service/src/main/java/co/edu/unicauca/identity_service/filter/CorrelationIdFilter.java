package co.edu.unicauca.identity_service.filter;

import java.io.IOException;
import java.util.UUID;

import co.edu.unicauca.identity_service.util.LogSanitizer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Propagación del Correlation ID (sección 32).
 * <p>Toma {@code X-Correlation-ID} que llega desde el API Gateway (o genera un
 * UUID si falta o no cumple el formato letras/números/guion de máximo 64), lo
 * inyecta en el MDC de logging y lo devuelve en la respuesta para trazabilidad
 * extremo a extremo. Con {@code @Order(HIGHEST_PRECEDENCE)} corre
 * antes que la cadena de seguridad y que los beans de negocio, de modo que todos
 * los logs de la request llevan el correlationId. El MDC se limpia al terminar
 * porque el hilo servlet se reutiliza entre requests.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
    public static final String CORRELATION_ID_MDC = "correlationId";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String correlationId = request.getHeader(CORRELATION_ID_HEADER);
        if (!LogSanitizer.isValidCorrelationId(correlationId)) {
            correlationId = UUID.randomUUID().toString();
        }
        MDC.put(CORRELATION_ID_MDC, correlationId);
        response.setHeader(CORRELATION_ID_HEADER, correlationId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(CORRELATION_ID_MDC);
        }
    }
}