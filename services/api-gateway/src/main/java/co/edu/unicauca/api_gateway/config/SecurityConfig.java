package co.edu.unicauca.api_gateway.config;

import org.springframework.cloud.gateway.config.GlobalCorsProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.web.cors.reactive.CorsUtils;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Configuración de seguridad reactiva para el Gateway.
 *
 * El Gateway actúa como Resource Server (OAuth2): valida la firma del JWT
 * antes de permitir que la petición llegue a un microservicio downstream.
 *
 * Health y el preflight CORS técnico son públicos. Las solicitudes de negocio requieren JWT.
 * El resto de Actuator (metrics, prometheus, circuitbreakers, etc.) exige rol
 * ADMIN/SUPERADMIN: un JWT válido sin rol administrativo recibe 403.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    /** Claims custom emitidos por Auth0 (mismos que identity-service). */
    static final String ROL_CLAIM = "https://urbanguard.com/rol";
    static final String STAFF_CLAIM = "https://urbanguard.com/staff";

    @Bean
    public CorsWebFilter corsWebFilter(GlobalCorsProperties gatewayCors) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        gatewayCors.getCorsConfigurations().forEach(source::registerCorsConfiguration);
        return new CorsWebFilter(source);
    }

    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter scopesConverter = new JwtGrantedAuthoritiesConverter();
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<GrantedAuthority> scopes = scopesConverter.convert(jwt);
            Set<GrantedAuthority> authorities = new HashSet<>(scopes != null ? scopes : Set.of());
            Object rol = jwt.getClaim(ROL_CLAIM);
            if (rol != null && !rol.toString().isBlank()) {
                authorities.add(new SimpleGrantedAuthority("ROLE_" + rol));
            }
            if (Boolean.TRUE.equals(jwt.getClaim(STAFF_CLAIM))) {
                authorities.add(new SimpleGrantedAuthority("ROLE_SUPERADMIN"));
            }
            return authorities;
        });
        return converter;
    }

    @Bean
    public SecurityWebFilterChain springSecurityFilterChain(ServerHttpSecurity http) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .pathMatchers("/actuator/**").hasAnyRole("ADMIN", "SUPERADMIN")
                        .pathMatchers(HttpMethod.POST, "/api/auth/password-reset").permitAll()
                        .matchers(exchange -> CorsUtils.isPreFlightRequest(exchange.getRequest())
                                ? ServerWebExchangeMatcher.MatchResult.match()
                                : ServerWebExchangeMatcher.MatchResult.notMatch()).permitAll()
                        .anyExchange().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(new ReactiveJwtAuthenticationConverterAdapter(
                                jwtAuthenticationConverter()))))
                .build();
    }
}
