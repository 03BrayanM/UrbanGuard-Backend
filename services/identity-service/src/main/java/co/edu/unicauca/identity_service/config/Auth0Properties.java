package co.edu.unicauca.identity_service.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parámetros de la Auth0 Management API. Único microservicio autorizado a usarla.
 * Los valores vienen de variables de entorno (nunca hardcodeados): AUTH0_DOMAIN,
 * AUTH0_CLIENT_ID, AUTH0_CLIENT_SECRET, AUTH0_MANAGEMENT_AUDIENCE, AUTH0_CONNECTION y
 * AUTH0_ADMIN_ROLE_ID (id del rol ADMIN creado en Auth0).
 */
@ConfigurationProperties(prefix = "app.auth0")
public record Auth0Properties(
        String domain,
        String clientId,
        String clientSecret,
        String audience,
        String connection,
        Duration timeout,
        String adminRoleId,
        String residentRoleId,
        String guardRoleId,
        String dbConnectionId,
        String passwordChangeResultUrl,
        Duration passwordChangeTtl) {

    public Auth0Properties {
        if (passwordChangeTtl == null) {
            passwordChangeTtl = Duration.ofSeconds(300);
        }
    }
}