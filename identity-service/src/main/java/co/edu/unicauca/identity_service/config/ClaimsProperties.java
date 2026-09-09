package co.edu.unicauca.identity_service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Nombres de los custom claims definidos por UrbanGuard (sección 22). El contenido
 * lo inyecta Auth0 a partir de {@code app_metadata}; User Service solo los lee
 * del JWT y nunca confía en datos equivalentes enviados por el cliente (sección 23).
 */
@ConfigurationProperties(prefix = "app.claims")
public record ClaimsProperties(String rol, String conjuntoId) {
}