package co.edu.unicauca.notification_service.config;

import co.edu.unicauca.notification_service.exception.ApiErrorWriter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Configuración de seguridad del servicio.
 *
 * <p><strong>Zero Trust distribuido:</strong> NO se asume que el API Gateway ya
 * validó el JWT. Se configura como OAuth2 Resource Server y valida el token
 * localmente (firma vía JWKS, expiración, issuer y audiencia) sin llamar a
 * Auth0 en cada request.
 *
 * <p><strong>Autorización por datos:</strong> los endpoints de tokens de
 * dispositivo y de la bandeja no dependen de claims de rol en el JWT. La
 * autorización se valida server-side contra las membresías vigentes en
 * community-service.
 *
 * <p>Los fallos de autenticación/autorización de la cadena de filtros se
 * serializan como {@link co.edu.unicauca.notification_service.exception.ApiError}
 * para que el cliente reciba el mismo contrato JSON que en los errores de
 * controlador.
 */
@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties({IdentityClientProperties.class,
		CommunityClientProperties.class, RabbitProperties.class, FirebaseProperties.class,
		SenderProperties.class})
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, ApiErrorWriter errorWriter) throws Exception {
		BearerTokenAuthenticationEntryPoint bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
		AuthenticationEntryPoint apiEntryPoint = (request, response, exception) -> {
			bearerEntryPoint.commence(request, response, exception);
			errorWriter.write(request, response, HttpStatus.UNAUTHORIZED, "Autenticación requerida");
		};
		http
				// CSRF desactivado a propósito: esto es un Resource Server stateless
				// que se autentica con Bearer JWT en cada petición y no usa cookies de
				// sesión, así que no existe credencial ambiental que un tercero pueda
				// reutilizar. La propia regla java:S4502 contempla esta excepción, pero
				// al haber pasado de Security Hotspot a issue ya no se puede marcar
				// como "Safe" en la interfaz, de modo que se excluye aquí la línea.
				.csrf(AbstractHttpConfigurer::disable) // NOSONAR(java:S4502)
				.sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(auth -> auth
						// Observabilidad pública para probes de orquestación.
						.requestMatchers("/actuator/health", "/actuator/health/**", "/error")
						.permitAll()
						.anyRequest().authenticated())
				.exceptionHandling(errors -> errors
						.authenticationEntryPoint(apiEntryPoint)
						.accessDeniedHandler((request, response, exception) -> errorWriter.write(
								request, response, HttpStatus.FORBIDDEN, "Acceso denegado")))
				.oauth2ResourceServer(oauth2 -> oauth2
						.authenticationEntryPoint(apiEntryPoint)
						.jwt(Customizer.withDefaults()));
		return http.build();
	}
}
