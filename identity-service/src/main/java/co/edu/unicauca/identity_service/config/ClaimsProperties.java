package co.edu.unicauca.identity_service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Nombres de los custom claims definidos por UrbanGuard (sección 22). El contenido
 * lo inyecta Auth0; este servicio solo los lee del JWT para autorización y nunca
 * confía en datos equivalentes enviados por el cliente (sección 23).
 *
 * <p>Usuario puro: solo se usa el claim {@code rol} (RBAC). El {@code conjunto_id}
 * lo consumen otros servicios; aquí ya no se persiste ni aísla por conjunto.
 */
@ConfigurationProperties(prefix = "app.claims")
public record ClaimsProperties(String rol) {
}