package co.edu.unicauca.community_service.security;

import co.edu.unicauca.community_service.exception.ApiErrorWriter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;

@Configuration
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, ApiErrorWriter errorWriter) throws Exception {
		BearerTokenAuthenticationEntryPoint bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
		AuthenticationEntryPoint apiEntryPoint = (request, response, exception) -> {
			bearerEntryPoint.commence(request, response, exception);
			errorWriter.write(request, response, HttpStatus.UNAUTHORIZED, "Autenticación requerida");
		};
		http
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(authorize -> authorize
				.requestMatchers("/actuator/health").permitAll()
				.anyRequest().authenticated())
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint(apiEntryPoint)
				.accessDeniedHandler((request, response, exception) -> errorWriter.write(
					request, response, HttpStatus.FORBIDDEN, "Acceso denegado")))
			.oauth2ResourceServer(resourceServer -> resourceServer
				.authenticationEntryPoint(apiEntryPoint)
				.jwt(Customizer.withDefaults()));

		return http.build();
	}
}
