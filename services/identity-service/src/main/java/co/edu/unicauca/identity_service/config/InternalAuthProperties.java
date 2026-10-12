package co.edu.unicauca.identity_service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.security.access.AccessDeniedException;

/**
 * Secreto compartido para llamadas servicio-a-servicio (S2S) que no pasan por el
 * API Gateway. Lo envía community-service en el header {@code X-Internal-Key} al
 * invocar endpoints internos de Auth0 Organizations; identifica que la llamada
 * proviene de un servicio confiable del backend y no del frontend.
 */
@ConfigurationProperties(prefix = "app.internal")
public record InternalAuthProperties(String sharedSecret) {

	/**
	 * Valida que {@code internalKey} coincida con el secreto configurado.
	 * Lanza {@link AccessDeniedException} si la clave es nula, vacía o incorrecta.
	 *
	 * @param internalKey valor recibido en el header {@code X-Internal-Key}
	 */
	public void requireValidKey(String internalKey) {
		if (sharedSecret == null || sharedSecret.isBlank() || !sharedSecret.equals(internalKey)) {
			throw new AccessDeniedException("Llamada interna no autorizada");
		}
	}
}