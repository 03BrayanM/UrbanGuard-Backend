package co.edu.unicauca.api_gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@ActiveProfiles("test")
class ApiGatewayApplicationTests {

	@Autowired
	private WebTestClient webTestClient;

	@Test
	void contextLoads() {
	}

	@Test
	void whenRequestToUnknownRoute_thenReturns404() {
		webTestClient.get()
				.uri("/api/unknown-endpoint")
				.exchange()
				.expectStatus().isNotFound();
	}

	@Test
	void whenRequestHasCorrelationId_thenResponseEchoesIt() {
		String correlationId = "test-correlation-123";

		webTestClient.get()
				.uri("/api/unknown-route")
				.header("X-Correlation-ID", correlationId)
				.exchange()
				.expectStatus().isNotFound()
				.expectHeader().valueEquals("X-Correlation-ID", correlationId);
	}

	@Test
	void whenRequestWithoutCorrelationId_thenGatewayGeneratesOne() {
		webTestClient.get()
				.uri("/api/unknown-route")
				.exchange()
				.expectStatus().isNotFound()
				.expectHeader().exists("X-Correlation-ID");
	}

	@Test
	void whenActuatorHealthCalled_thenReturnsUp() {
		webTestClient.get()
				.uri("/actuator/health")
				.exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.status").isEqualTo("UP");
	}

	@Test
	void whenRequestToIdentityRouteWithDownstreamDown_thenResponseIsNot404() {
		// El route existe (identity-service), así que el resultado NO debe ser 404.
		// El downstream no está corriendo: el Gateway responderá 502/503/500/504.
		webTestClient.get()
				.uri("/api/users/test")
				.exchange()
				.expectStatus().value(status -> assertThat(status).isNotEqualTo(404));
	}

	@Test
	void whenRouteDefinitionExists_thenServiceHasTwoRoutes() {
		webTestClient.get()
				.uri("/actuator/gateway/routes")
				.exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$").isArray()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].route_id").value(id ->
						assertThat(id).isIn("identity-service", "community-service"))
				.jsonPath("$[1].route_id").value(id ->
						assertThat(id).isIn("identity-service", "community-service"));
	}
}