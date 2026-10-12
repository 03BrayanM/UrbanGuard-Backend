package co.edu.unicauca.notification_service.config;

import java.net.http.HttpClient;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Clientes HTTP hacia los servicios del backend. Ambos reenvían el JWT del
 * usuario final (patrón {@code IdentityClient} de community-service): este
 * servicio no usa secreto S2S porque solo consume endpoints autenticados por
 * usuario ({@code GET /api/users/me} y {@code GET /api/community/me}).
 *
 * <p>El nombre de cada {@code @Bean} es el que usan los clientes al inyectar
 * ({@code @Qualifier("identityRestClient")}), así que no hace falta repetir la
 * anotación aquí.
 */
@Configuration
public class ServiceClientsConfig {

	@Bean
	RestClient identityRestClient(RestClient.Builder builder, IdentityClientProperties properties) {
		HttpClient httpClient = HttpClient.newBuilder()
				.connectTimeout(properties.connectTimeout())
				.build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
		factory.setReadTimeout(properties.readTimeout());
		return builder.requestFactory(factory).baseUrl(properties.baseUrl().toString()).build();
	}

	@Bean
	RestClient communityRestClient(RestClient.Builder builder, CommunityClientProperties properties) {
		HttpClient httpClient = HttpClient.newBuilder()
				.connectTimeout(properties.connectTimeout())
				.build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
		factory.setReadTimeout(properties.readTimeout());
		return builder.requestFactory(factory).baseUrl(properties.baseUrl().toString()).build();
	}
}
