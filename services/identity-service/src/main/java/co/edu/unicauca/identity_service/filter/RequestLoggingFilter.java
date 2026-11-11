package co.edu.unicauca.identity_service.filter;

import java.io.IOException;

import co.edu.unicauca.identity_service.util.LogSanitizer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Logging de cada request (sección 31): método, ruta, duration, status y userId
 * (sujeto del JWT) cuando hay autenticación. El correlationId está en el MDC
 * (CorrelationIdFilter). Jamás se registran tokens, passwords ni secrets.
 */
@Component
public class RequestLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long start = System.currentTimeMillis();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long durationMs = System.currentTimeMillis() - start;
            log.info("request method={} path={} status={} durationMs={} user={}",
                    request.getMethod(),
                    LogSanitizer.sanitize(request.getRequestURI()),
                    response.getStatus(),
                    durationMs,
                    LogSanitizer.sanitize(currentUserId()));
        }
    }

    private String currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            return jwt.getSubject();
        }
        return "anon";
    }
}