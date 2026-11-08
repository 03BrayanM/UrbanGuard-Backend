package co.edu.unicauca.api_gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import reactor.core.publisher.Mono;

import java.security.Principal;

/**
 * Configuración del KeyResolver para el Rate Limiter.
 *
 * Define la clave que identifica al consumidor en el Token Bucket.
 * Se usa el usuario autenticado si existe; de lo contrario, la IP del cliente.
 */
@Configuration
public class RateLimiterConfig {

    @Bean
    @Primary
    public KeyResolver userKeyResolver() {
        return exchange -> exchange.getPrincipal()
                .map(Principal::getName)
                .switchIfEmpty(Mono.justOrEmpty(
                        exchange.getRequest().getRemoteAddress() != null
                                ? exchange.getRequest().getRemoteAddress().getAddress().getHostAddress()
                                : "anonymous"
                ));
    }

    @Bean
    public KeyResolver clientIpKeyResolver() {
        return exchange -> Mono.justOrEmpty(exchange.getRequest().getRemoteAddress())
                .map(address -> address.getAddress() != null
                        ? address.getAddress().getHostAddress()
                        : address.getHostString())
                .filter(key -> !key.isBlank())
                .switchIfEmpty(Mono.just("anonymous"));
    }
}