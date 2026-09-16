package co.edu.unicauca.community_service.security;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import co.edu.unicauca.community_service.exception.ApiErrorWriter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(
	controllers = SecurityConfigTests.TestController.class,
	properties = {
		"AUTH0_ISSUER_URI=https://issuer.test/",
		"AUTH0_AUDIENCE=urbanguard-test"
	})
@Import({SecurityConfig.class, ApiErrorWriter.class, SecurityConfigTests.TestController.class})
class SecurityConfigTests {

	private final MockMvc mockMvc;

	@MockitoBean
	private JwtDecoder jwtDecoder;

	@Autowired
	SecurityConfigTests(MockMvc mockMvc) {
		this.mockMvc = mockMvc;
	}

	@Test
	void protectedResourceRejectsMissingToken() throws Exception {
		mockMvc.perform(get("/test/protected"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.status").value(401))
			.andExpect(result -> org.assertj.core.api.Assertions.assertThat(
				result.getResponse().getHeader("WWW-Authenticate")).startsWith("Bearer"));
	}

	@Test
	void protectedResourceRejectsInvalidToken() throws Exception {
		when(jwtDecoder.decode("invalid-token")).thenThrow(new BadJwtException("Invalid token"));

		mockMvc.perform(get("/test/protected")
				.header("Authorization", "Bearer invalid-token"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.status").value(401))
			.andExpect(header().exists("WWW-Authenticate"));
	}

	@Test
	void protectedResourceAcceptsAuthenticatedJwt() throws Exception {
		Instant now = Instant.now();
		when(jwtDecoder.decode("valid-token")).thenReturn(org.springframework.security.oauth2.jwt.Jwt
			.withTokenValue("valid-token")
			.header("alg", "RS256")
			.subject("auth0|test-user")
			.audience(List.of("urbanguard-test"))
			.issuedAt(now)
			.expiresAt(now.plusSeconds(300))
			.build());

		mockMvc.perform(get("/test/protected")
				.header("Authorization", "Bearer valid-token"))
			.andExpect(status().isOk());
	}

	@RestController
	public static class TestController {

		@GetMapping("/test/protected")
		public String protectedResource() {
			return "ok";
		}
	}
}
