package co.edu.unicauca.api_gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;

/**
 * Configuración de seguridad reactiva para el Gateway.
 *
 * El Gateway actúa como Resource Server (OAuth2): valida la firma del JWT
 * antes de permitir que la petición llegue a un microservicio downstream.
 *
 * app.security.enabled
 *   - true  (produccion): todas las rutas requieren JWT válido.
 *   - false (desarrollo): todas las rutas son públicas.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Value("${app.security.enabled:false}")
    private boolean securityEnabled;

    @Bean
    public SecurityWebFilterChain springSecurityFilterChain(ServerHttpSecurity http) {
        ServerHttpSecurity serverHttpSecurity = http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(exchanges -> {
                    exchanges
                            .pathMatchers("/actuator/**").permitAll()
                            .pathMatchers("/fallback/**").permitAll()
                            .pathMatchers("/api/auth/**").permitAll();

                    if (securityEnabled) {
                        exchanges.anyExchange().authenticated();
                    } else {
                        exchanges.anyExchange().permitAll();
                    }
                });

        if (securityEnabled) {
            serverHttpSecurity.oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));
        }

        return serverHttpSecurity.build();
    }
}