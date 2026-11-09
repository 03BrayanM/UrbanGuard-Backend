package co.edu.unicauca.identity_service.config;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import co.edu.unicauca.identity_service.security.Claims;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Configuración de seguridad del servicio (secciones 21-24, 42).
 *
 * <p><strong>Zero Trust distribuido:</strong> User Service NO asume que el API
 * Gateway ya validó el JWT. Se configura como OAuth2 Resource Server y valida el
 * token localmente (firma vía JWKS, expiración, issuer y audiencia) sin llamar a
 * Auth0 en cada request. Es la decisión documentada en ARCHITECTURE.md §6.
 *
 * <p><strong>RBAC y custom claims:</strong> el rol llega en el claim
 * {@code https://urbanguard.com/rol} y se traduce a authority {@code ROLE_*} vía
 * {@link JwtAuthenticationConverter}. El claim lo emite Auth0 (los roles de
 * UrbanGuard); este servicio solo lo lee para autorizar. Usuario puro: no hay
 * {@code conjunto_id} que aislar aquí.
 *
 * <p><strong>Superadmin de plataforma (capa 2.3):</strong> el claim
 * {@code https://urbanguard.com/staff} añade la authority {@code ROLE_SUPERADMIN}
 * independientemente del rol de negocio, coexistiendo ambas authorities.
 */
@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties({Auth0Properties.class, ClaimsProperties.class, InternalAuthProperties.class})
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ClaimsProperties claimsProperties) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Observabilidad pública para probes de orquestación y scraping.
                        .requestMatchers("/actuator/health", "/actuator/health/**",
                                "/actuator/info", "/actuator/metrics", "/actuator/metrics/**",
                                "/actuator/prometheus", "/actuator/prometheus/**", "/error",
                                "/api/users/*/rol", "/api/users/internal/**", "/api/users/staff",
                                "/api/auth0/organizations/*/members",
                                "/api/auth0/organizations/*/members/*")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/password-reset").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter(claimsProperties))));
        return http.build();
    }

    @Bean
    Converter<Jwt, ? extends AbstractAuthenticationToken> jwtAuthenticationConverter(ClaimsProperties claimsProperties) {
        JwtGrantedAuthoritiesConverter scopesConverter = new JwtGrantedAuthoritiesConverter();
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<GrantedAuthority> scopes = scopesConverter.convert(jwt);
            Set<GrantedAuthority> authorities = new HashSet<>(scopes != null ? scopes : Set.of());
            String rol = Claims.rol(jwt, claimsProperties);
            // El claim ya viene en mayúsculas (RESIDENT/GUARD/ADMIN).
            if (rol != null && !rol.isBlank()) {
                authorities.add(new SimpleGrantedAuthority("ROLE_" + rol));
            }
            if (Claims.superadmin(jwt, claimsProperties)) {
                authorities.add(new SimpleGrantedAuthority("ROLE_SUPERADMIN"));
            }
            return authorities;
        });
        return converter;
    }
}