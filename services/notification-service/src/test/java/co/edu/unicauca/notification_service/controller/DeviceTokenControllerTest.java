package co.edu.unicauca.notification_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.notification_service.config.SecurityConfig;
import co.edu.unicauca.notification_service.exception.ApiErrorWriter;
import co.edu.unicauca.notification_service.exception.GlobalExceptionHandler;
import co.edu.unicauca.notification_service.service.DeviceTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = DeviceTokenController.class, properties = {
		"AUTH0_ISSUER_URI=https://issuer.test/",
		"AUTH0_AUDIENCE=urbanguard-test"
})
@Import({SecurityConfig.class, GlobalExceptionHandler.class, ApiErrorWriter.class})
class DeviceTokenControllerTest {

	@Autowired
	MockMvc mvc;
	@MockitoBean
	JwtDecoder jwtDecoder;
	@MockitoBean
	DeviceTokenService service;

	@Test
	void rejectsMissingToken() throws Exception {
		mvc.perform(post("/api/notifications/device-token")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"fcmToken\":\"x\",\"conjuntoId\":\"" + UUID.randomUUID() + "\"}"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void registersTokenWithAuthenticatedJwt() throws Exception {
		when(jwtDecoder.decode("valido")).thenReturn(jwt("valido"));
		doNothing().when(service).register(any(), anyString());
		UUID conjunto = UUID.randomUUID();

		mvc.perform(post("/api/notifications/device-token")
				.header("Authorization", "Bearer valido")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"fcmToken\":\"fcm-1\",\"deviceId\":\"dev-1\",\"conjuntoId\":\"" + conjunto + "\"}"))
				.andExpect(status().isNoContent());

		verify(service).register(any(), anyString());
	}

	@Test
	void deregistersTokenWithAuthenticatedJwt() throws Exception {
		when(jwtDecoder.decode("valido")).thenReturn(jwt("valido"));
		doNothing().when(service).deregister(any(), anyString());

		mvc.perform(delete("/api/notifications/device-token")
				.header("Authorization", "Bearer valido")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"fcmToken\":\"fcm-1\"}"))
				.andExpect(status().isNoContent());

		verify(service).deregister(any(), anyString());
	}

	@Test
	void rejectsInvalidBody() throws Exception {
		when(jwtDecoder.decode("valido")).thenReturn(jwt("valido"));

		mvc.perform(post("/api/notifications/device-token")
				.header("Authorization", "Bearer valido")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{}"))
				.andExpect(status().isBadRequest());
	}

	private Jwt jwt(String value) {
		Instant now = Instant.now();
		return Jwt.withTokenValue(value)
				.header("alg", "RS256")
				.subject("auth0|test-user")
				.audience(List.of("urbanguard-test"))
				.issuedAt(now)
				.expiresAt(now.plusSeconds(300))
				.build();
	}
}
